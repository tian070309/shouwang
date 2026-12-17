package com.example.shouwang.service;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.util.Log;

import androidx.annotation.Nullable;

import com.amap.api.location.AMapLocation;
import com.amap.api.location.AMapLocationClient;
import com.amap.api.location.AMapLocationClientOption;
import com.amap.api.location.AMapLocationListener;
import com.example.shouwang.db.AlertDao;
import com.example.shouwang.db.ContactDao;
import com.example.shouwang.db.FenceDao;
import com.example.shouwang.db.TrackDao;
import com.example.shouwang.location.FenceEvaluator;
import com.example.shouwang.model.Fence;
import com.example.shouwang.notify.NotificationHelper;
import com.example.shouwang.sms.SmsSender;

import java.util.ArrayList;
import java.util.List;

/**
 * 守护服务 —— 这个 App 真正干活的地方。
 *
 * 为什么必须用「前台服务」，而不是把定位写在 Activity 里：
 * 1) Activity 一退到后台就可能被系统回收，定位随即停止，"守护"就断了；
 * 2) Android 8.0 起，后台应用不能长时间持有定位，会被系统掐掉（后台执行限制）；
 * 3) 前台服务挂一条常驻通知，等于向系统"报备"：我在做用户看得见的事，
 *    系统就不会随便杀它——代价是用户永远能看到这条通知，这是明码标价。
 *
 * 组件关系（写报告可以照这个画）：
 *   MainActivity --startService--> LocationService
 *   LocationService --sendBroadcast--> MainActivity 里动态注册的 BroadcastReceiver
 *   LocationService --NotificationManager--> 系统通知栏
 *   LocationService --SmsManager--> 紧急联系人
 * 一个 Activity + 一个 Service + 一个 Receiver，跨组件用 Intent/广播通信，
 * 正好凑齐课程要求的「4 个以上组件且相互串联」。
 */
public class LocationService extends Service {

    private static final String TAG = "LocationService";

    /** 服务把定位结果通过这条广播推给界面 */
    public static final String ACTION_LOCATION = "com.example.shouwang.action.LOCATION";
    public static final String EXTRA_LAT = "lat";
    public static final String EXTRA_LNG = "lng";
    public static final String EXTRA_ACCURACY = "accuracy";

    /** 界面改动了围栏，让服务重新读一次库 */
    public static final String ACTION_RELOAD_FENCES = "com.example.shouwang.action.RELOAD_FENCES";

    /** 常驻通知的 id，和围栏告警的 id 分开，互不覆盖 */
    private static final int NOTIF_ID_RUNNING = 100;

    private AMapLocationClient locationClient;
    private TrackDao trackDao;
    private FenceDao fenceDao;
    private ContactDao contactDao;
    private AlertDao alertDao;
    private FenceEvaluator evaluator;

    private final List<Fence> fences = new ArrayList<>();

    /** 上次告警的时间，用来做冷却 */
    private long lastAlertTime = 0L;
    private static final long ALERT_COOLDOWN_MS = 10 * 60 * 1000L;

    /** 精度差于这个值（米）的点直接丢掉 */
    private static final float MAX_USABLE_ACCURACY = 150f;

    @Override
    public void onCreate() {
        super.onCreate();
        trackDao = new TrackDao(this);
        fenceDao = new FenceDao(this);
        contactDao = new ContactDao(this);
        alertDao = new AlertDao(this);
        evaluator = new FenceEvaluator();
        evaluator.restore(this);
        NotificationHelper.createChannel(this);
    }

    /**
     * 注意返回值：
     * START_STICKY —— 被系统杀掉后自动重建，重建时 intent 为 null。
     * 守护类应用必须选它，否则用户一划掉任务就永远不工作了。
     */
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // 界面只是改了围栏，不需要重启定位
        if (intent != null && ACTION_RELOAD_FENCES.equals(intent.getAction())) {
            loadFences();
            return START_STICKY;
        }

        // 前台服务的第一件事：把自己"挂"到通知栏，超时（5 秒）没挂上系统就崩你
        startForeground(NOTIF_ID_RUNNING, NotificationHelper.runningBuilder(this).build());

        loadFences();
        startLocation();

        return START_STICKY;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        // 不提供绑定：界面只通过广播收数据，比 bind 简单，也足够用
        return null;
    }

    private void loadFences() {
        List<Fence> list = fenceDao.queryAll();
        fences.clear();
        fences.addAll(list);
        Log.d(TAG, "服务加载围栏: " + list.size() + " 个");
    }

    private void startLocation() {
        if (locationClient != null) {
            return;   // 已经在定位了，别重复启动
        }
        try {
            AMapLocationClient.updatePrivacyShow(this, true, true);
            AMapLocationClient.updatePrivacyAgree(this, true);

            locationClient = new AMapLocationClient(getApplicationContext());

            AMapLocationClientOption option = new AMapLocationClientOption();
            option.setLocationMode(AMapLocationClientOption.AMapLocationMode.Hight_Accuracy);
            option.setInterval(2000);
            option.setNeedAddress(true);
            // 注意：这里不要设置 setLocationPurpose(SignIn)。
            // 那个值是"签到"场景，SDK 会按「应用在前台、定位一次即可」来优化，
            // 一退到后台就不再回调——前台服务就白起了。
            locationClient.setLocationOption(option);

            locationClient.setLocationListener(new AMapLocationListener() {
                @Override
                public void onLocationChanged(AMapLocation location) {
                    handleLocation(location);
                }
            });

            locationClient.startLocation();
            Log.d(TAG, "服务已开始定位");
        } catch (Exception e) {
            Log.e(TAG, "启动定位失败", e);
        }
    }

    private void handleLocation(AMapLocation location) {
        if (location == null || location.getErrorCode() != 0) {
            return;
        }

        double lat = location.getLatitude();
        double lng = location.getLongitude();
        float accuracy = location.getAccuracy();

        // 每个点都落库，这就是轨迹
        trackDao.insert(lat, lng, accuracy, location.getSpeed(), location.getTime());

        // 把结果推给界面（界面没在前台时没人接，广播自然丢弃，不影响服务）
        Intent intent = new Intent(ACTION_LOCATION);
        intent.setPackage(getPackageName());
        intent.putExtra(EXTRA_LAT, lat);
        intent.putExtra(EXTRA_LNG, lng);
        intent.putExtra(EXTRA_ACCURACY, accuracy);
        sendBroadcast(intent);

        checkFences(lat, lng, accuracy);
    }

    private void checkFences(double lat, double lng, float accuracy) {
        // 误差 550 米的点足够把"在教室"判成"在两站路外"，宁可少判不可误判
        if (accuracy > MAX_USABLE_ACCURACY) {
            return;
        }

        for (Fence f : fences) {
            if (!f.enabled) {
                continue;
            }
            if (!evaluator.update(f, lat, lng)) {
                continue;
            }

            // 结论一变立刻落盘，防止被杀后重启又重判一次
            evaluator.persist(this);

            boolean outside = evaluator.getConfirmedState(f.id) == FenceEvaluator.OUTSIDE;
            Log.w(TAG, "围栏「" + f.name + "」" + (outside ? "已越界" : "已返回"));

            long now = System.currentTimeMillis();
            if (now - lastAlertTime < ALERT_COOLDOWN_MS) {
                continue;
            }
            lastAlertTime = now;

            String title = "围栏「" + f.name + "」" + (outside ? "越界提醒" : "已返回");
            String content = SmsSender.buildMessage(f, lat, lng, outside);
            NotificationHelper.show(this, (int) f.id, title, content);

            boolean smsOk = false;
            if (outside) {
                smsOk = SmsSender.send(this, contactDao.getPrimaryPhone(), content);
            }

            // 通知划走就没了、短信发完就沉底了，只有这张表能留下"发生过什么"。
            // 关 8 的「报警记录」页读的就是这里。
            alertDao.insert(outside ? "OUT" : "IN", f.id, lat, lng, now, smsOk);
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (locationClient != null) {
            locationClient.stopLocation();
            locationClient.onDestroy();
            locationClient = null;
        }
        trackDao.close();
        fenceDao.close();
        contactDao.close();
    }
}
