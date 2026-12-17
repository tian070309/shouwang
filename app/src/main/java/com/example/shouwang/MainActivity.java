package com.example.shouwang;

import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.amap.api.maps.AMap;
import com.amap.api.maps.CameraUpdateFactory;
import com.amap.api.maps.MapView;
import com.amap.api.maps.MapsInitializer;
import com.amap.api.maps.model.Circle;
import com.amap.api.maps.model.CircleOptions;
import com.amap.api.maps.model.LatLng;
import com.amap.api.maps.model.LatLngBounds;
import com.amap.api.maps.model.Marker;
import com.amap.api.maps.model.MarkerOptions;
import com.amap.api.maps.model.Polyline;
import com.amap.api.maps.model.PolylineOptions;
import com.example.shouwang.db.ContactDao;
import com.example.shouwang.db.FenceDao;
import com.example.shouwang.db.TrackDao;
import com.example.shouwang.location.FenceEvaluator;
import com.example.shouwang.model.Fence;
import com.example.shouwang.model.TrackPoint;
import com.example.shouwang.service.LocationService;
import com.example.shouwang.sms.SmsSender;
import com.example.shouwang.util.TrackUtil;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * 界面层：只负责"看"和"改"。
 *
 * 从关 6 开始，定位、落库、判围栏全都不在这里了，都在 LocationService 里。
 * 这里只做三件事：
 *   1) 启动服务
 *   2) 动态注册广播接收器，接收服务推来的最新位置
 *   3) 让用户建围栏、设紧急联系人
 *
 * 这种"界面只管界面"的分层，是 Android 开发里最重要的一条纪律：
 * Activity 随时会死，Service 才是能干长久活的地方。
 */
public class MainActivity extends AppCompatActivity {

    private static final String TAG = "Shouwang";
    private static final float DEFAULT_ZOOM = 17f;

    private MapView mapView;
    private AMap aMap;
    private Marker meMarker;
    private boolean cameraMoved = false;

    /** 是否正在看轨迹：是的话实时定位就不许抢相机 */
    private boolean trackMode = false;
    private double lastLat;
    private double lastLng;
    private boolean hasLast = false;

    private FenceDao fenceDao;
    private ContactDao contactDao;
    private TrackDao trackDao;

    private LocationReceiver locationReceiver;

    /** 当前所有围栏，用来重画 */
    private final List<Fence> fences = new ArrayList<>();
    private final List<Circle> fenceCircles = new ArrayList<>();
    private final List<Marker> fenceMarkers = new ArrayList<>();

    /** 轨迹线 + 起终点标记，重画前先清掉 */
    private Polyline trackLine;
    private final List<Marker> trackMarkers = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // 高德《合规使用规定》：必须先同意隐私政策，才能创建地图对象
        MapsInitializer.updatePrivacyShow(this, true, true);
        MapsInitializer.updatePrivacyAgree(this, true);

        setContentView(R.layout.activity_main);

        mapView = findViewById(R.id.map_view);
        mapView.onCreate(savedInstanceState);   // 必须传 savedInstanceState
        aMap = mapView.getMap();

        fenceDao = new FenceDao(this);
        contactDao = new ContactDao(this);
        trackDao = new TrackDao(this);

        addSettingsButton();
        aMap.setOnMapLongClickListener(latLng -> showFenceDialog(latLng));

        loadFences();
        registerLocationReceiver();
        startGuardService();
    }

    // ==================== 与服务通信 ====================

    /** 动态注册：只在自己活着的时候收广播，合适——界面没了就不需要更新了 */
    private void registerLocationReceiver() {
        locationReceiver = new LocationReceiver();
        IntentFilter filter = new IntentFilter(LocationService.ACTION_LOCATION);
        // RECEIVER_NOT_EXPORTED：别的 App 不能伪造这条广播来骗我们
        ContextCompat.registerReceiver(this, locationReceiver, filter,
                ContextCompat.RECEIVER_NOT_EXPORTED);
    }

    private void startGuardService() {
        Intent intent = new Intent(this, LocationService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // 8.0 起必须用 startForegroundService，否则服务起来 5 秒内没挂通知就被杀
            startForegroundService(intent);
        } else {
            startService(intent);
        }
    }

    /**
     * 把 App 加进「不受电池优化限制」名单。
     *
     * 为什么前台服务还不够：系统为了省电，会把长时间在后台的应用"冻结"
     * （进程还在，但 CPU 时间片不给、网络和定位回调被挂起）。
     * 前台服务能挡住"被直接杀掉"，但挡不住"被冻住"。
     * 这一步是让系统"已知并同意"我们持续运行——代价是用户会看到一次系统弹框，
     * 所以必须由用户自己点，不能偷偷做。
     */
    private void requestIgnoreBatteryOptimizations() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return;
        }
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())) {
            Toast.makeText(this, "已经在白名单里了", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception e) {
            // 极少数 ROM 没有这个页面，退回到"电池优化"总页
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    /** 让服务重新读一次围栏表（建了/删了围栏之后调用） */
    private void notifyServiceReloadFences() {        Intent intent = new Intent(this, LocationService.class);
        intent.setAction(LocationService.ACTION_RELOAD_FENCES);
        startService(intent);
    }

    private class LocationReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            double lat = intent.getDoubleExtra(LocationService.EXTRA_LAT, 0);
            double lng = intent.getDoubleExtra(LocationService.EXTRA_LNG, 0);
            if (lat == 0 && lng == 0) {
                return;
            }
            LatLng pos = new LatLng(lat, lng);

            lastLat = lat;
            lastLng = lng;
            hasLast = true;

            if (meMarker == null) {
                meMarker = aMap.addMarker(new MarkerOptions().position(pos).title("我的位置"));
            } else {
                meMarker.setPosition(pos);
            }

            // 看轨迹的时候不要抢镜头：每 2 秒来一个定位点，
            // 要是每次都把相机拉回当前位置，刚刚框好的轨迹瞬间就看不见了。
            if (!cameraMoved && !trackMode) {
                aMap.moveCamera(CameraUpdateFactory.newLatLngZoom(pos, DEFAULT_ZOOM));
                cameraMoved = true;
            }
        }
    }

    // ==================== 围栏 ====================

    private void showFenceDialog(final LatLng center) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);

        final EditText etName = new EditText(this);
        etName.setHint("围栏名称，例如：家");
        etName.setText("我的围栏");
        box.addView(etName);

        final EditText etRadius = new EditText(this);
        etRadius.setHint("半径（米）");
        etRadius.setInputType(InputType.TYPE_CLASS_NUMBER);
        etRadius.setText("200");
        box.addView(etRadius);

        new AlertDialog.Builder(this)
                .setTitle("以长按位置为中心建围栏")
                .setView(box)
                .setPositiveButton("保存", (dialog, which) -> {
                    String name = etName.getText().toString().trim();
                    if (name.isEmpty()) {
                        name = "围栏";
                    }

                    int radius = 200;
                    try {
                        radius = Integer.parseInt(etRadius.getText().toString().trim());
                    } catch (Exception ignore) {
                        // 没填或填了非数字，就用默认 200 米
                    }
                    if (radius < 50) {
                        radius = 50;   // 太小会被定位误差吃掉
                    }

                    Fence fence = new Fence(name, center.latitude, center.longitude, radius);
                    long id = fenceDao.insert(fence);
                    Log.d(TAG, "围栏已保存 id=" + id + " name=" + name + " radius=" + radius);

                    // 统一走 loadFences()：读库 → 刷新列表 → 重画，避免"界面有圈、数据里没有"
                    loadFences();
                    notifyServiceReloadFences();
                    Toast.makeText(this, "围栏「" + name + "」已保存", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void addSettingsButton() {
        Button btn = new Button(this);
        btn.setText("设置");

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM | Gravity.END;
        lp.setMargins(0, 0, 32, 160);   // 避开高德地图自带的缩放按钮

        btn.setOnClickListener(v -> showSettingsDialog());
        addContentView(btn, lp);
    }

    private void showSettingsDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);

        TextView tip = new TextView(this);
        tip.setText("越界时会同时弹通知并给这个号码发短信（留空则不发短信）：");
        box.addView(tip);

        final EditText etPhone = new EditText(this);
        etPhone.setHint("紧急联系人手机号");
        etPhone.setInputType(InputType.TYPE_CLASS_PHONE);
        etPhone.setText(contactDao.getPrimaryPhone());
        box.addView(etPhone);

        // 不用真走出去也能验短信链路：先确认「发得出去」，再谈「什么时候发」
        Button btnTestSms = new Button(this);
        btnTestSms.setText("发送一条测试短信");
        btnTestSms.setOnClickListener(v ->
                SmsSender.sendTest(this, etPhone.getText().toString().trim()));
        box.addView(btnTestSms);

        Button btnStop = new Button(this);
        btnStop.setText("停止守护（调试用）");
        btnStop.setOnClickListener(v -> {
            stopService(new Intent(this, LocationService.class));
            Toast.makeText(this, "守护已停止", Toast.LENGTH_SHORT).show();
        });
        box.addView(btnStop);

        // 国产 ROM 的保活开关：不申请这一步，后台跑几分钟就会被冻结
        Button btnBattery = new Button(this);
        btnBattery.setText("允许后台运行（关掉电池优化）");
        btnBattery.setOnClickListener(v -> requestIgnoreBatteryOptimizations());
        box.addView(btnBattery);

        // 关 7：把数据库里的轨迹点画成线
        Button btnTrack = new Button(this);
        btnTrack.setText("显示今日轨迹");
        btnTrack.setOnClickListener(v -> loadTodayTrack());
        box.addView(btnTrack);

        // 看完轨迹想回到实时位置，靠这个
        Button btnBack = new Button(this);
        btnBack.setText("回到当前位置");
        btnBack.setOnClickListener(v -> backToMe());
        box.addView(btnBack);

        new AlertDialog.Builder(this)
                .setTitle("守望设置")
                .setView(box)
                .setPositiveButton("保存", (dialog, which) -> {
                    contactDao.save(etPhone.getText().toString().trim());
                    Toast.makeText(this,
                            etPhone.getText().toString().trim().isEmpty()
                                    ? "已清空紧急联系人" : "紧急联系人已保存",
                            Toast.LENGTH_SHORT).show();
                })
                .setNeutralButton("清空全部围栏", (dialog, which) -> confirmDeleteAllFences())
                .setNegativeButton("关闭", null)
                .show();
    }

    // ==================== 关 7：轨迹回放 ====================

    /**
     * 读今天的轨迹点。
     *
     * "今天"的定义：本地时区当天 0 点之后。为什么要按天切？
     * 因为轨迹点越攒越多（一天上千个），全画出来既卡又看不清，
     * 真实产品都按时间段查询，这里先从"今天"开始。
     */
    private void loadTodayTrack() {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);

        List<TrackPoint> points = trackDao.querySince(c.getTimeInMillis());
        if (points.size() < 2) {
            Toast.makeText(this, "今天还没有轨迹（至少要有 2 个点）", Toast.LENGTH_SHORT).show();
            return;
        }
        drawTodayTrack(points);
    }

    /** 把一串点连成线，并把镜头拉到能看到整条线 */
    private void drawTodayTrack(List<TrackPoint> points) {
        // 重画前先清旧的，否则每点一次就叠一条
        if (trackLine != null) {
            trackLine.remove();
            trackLine = null;
        }
        for (Marker m : trackMarkers) {
            m.remove();
        }
        trackMarkers.clear();

        List<LatLng> latLngs = new ArrayList<>();
        for (TrackPoint p : points) {
            latLngs.add(new LatLng(p.latitude, p.longitude));
        }

        // 线的颜色用不透明蓝，宽度 12：手机上这个宽度看起来才像"走过的路"
        trackLine = aMap.addPolyline(new PolylineOptions()
                .addAll(latLngs)
                .width(12f)
                .color(0xCC1E88E5));

        LatLng start = latLngs.get(0);
        LatLng end = latLngs.get(latLngs.size() - 1);
        trackMarkers.add(aMap.addMarker(new MarkerOptions().position(start).title("起点")));
        trackMarkers.add(aMap.addMarker(new MarkerOptions().position(end).title("终点")));

        // LatLngBounds = "能装下这些点的最小矩形"，再让相机去框住它
        LatLngBounds.Builder builder = new LatLngBounds.Builder();
        for (LatLng ll : latLngs) {
            builder.include(ll);
        }

        // 进入"看轨迹"模式：之后每 2 秒来的定位点只更新蓝点，不许动相机
        trackMode = true;
        aMap.animateCamera(CameraUpdateFactory.newLatLngBounds(builder.build(), 120));

        // 总里程由 TrackUtil 算（那块留给你写）
        double meters = TrackUtil.totalMeters(points);
        Toast.makeText(this,
                "今日 " + points.size() + " 个点，全程 " + Math.round(meters) + " 米",
                Toast.LENGTH_LONG).show();
    }

    /** 退出轨迹模式，镜头回到人身上 */
    private void backToMe() {
        trackMode = false;
        if (hasLast) {
            aMap.moveCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(lastLat, lastLng), DEFAULT_ZOOM));
            cameraMoved = true;
        } else {
            Toast.makeText(this, "还没拿到定位", Toast.LENGTH_SHORT).show();
        }
        // 轨迹线留着不删——那是"刚才看过的东西"，误关了好找回来
    }

    private void confirmDeleteAllFences() {
        new AlertDialog.Builder(this)
                .setTitle("确认删除")
                .setMessage("会删除所有围栏，不可恢复。继续？")
                .setPositiveButton("确定删除", (dialog, which) -> {
                    fenceDao.deleteAll();
                    new FenceEvaluator().reset(this);   // 围栏都没了，状态也要清
                    loadFences();
                    notifyServiceReloadFences();
                    Toast.makeText(this, "已清空全部围栏", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void loadFences() {
        for (Circle c : fenceCircles) {
            c.remove();
        }
        fenceCircles.clear();

        for (Marker m : fenceMarkers) {
            m.remove();
        }
        fenceMarkers.clear();

        List<Fence> list = fenceDao.queryAll();
        Log.d(TAG, "加载围栏: " + list.size() + " 个");

        fences.clear();
        fences.addAll(list);

        for (Fence f : list) {
            drawFence(f);
        }
    }

    private void drawFence(Fence f) {
        LatLng center = new LatLng(f.latitude, f.longitude);

        Circle circle = aMap.addCircle(new CircleOptions()
                .center(center)
                .radius(f.radius)
                .strokeColor(0xFF2196F3)
                .strokeWidth(4f)
                .fillColor(0x332196F3));
        fenceCircles.add(circle);

        Marker marker = aMap.addMarker(new MarkerOptions()
                .position(center)
                .title(f.name)
                .snippet("半径 " + f.radius + " 米"));
        fenceMarkers.add(marker);
    }

    // ==================== 生命周期 ====================

    // MapView 不是普通 View，它有自己的渲染线程和 GL 上下文
    // 生命周期必须手动转发，否则切后台会黑屏、卡死、内存泄漏
    @Override
    protected void onResume() {
        super.onResume();
        mapView.onResume();
    }

    @Override
    protected void onPause() {
        super.onPause();
        mapView.onPause();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (locationReceiver != null) {
            unregisterReceiver(locationReceiver);
            locationReceiver = null;
        }
        if (fenceDao != null) {
            fenceDao.close();
        }
        if (contactDao != null) {
            contactDao.close();
        }
        if (trackDao != null) {
            trackDao.close();
        }
        // 注意：这里不 stopService。守护要一直在，界面退出不代表不守护了。
        mapView.onDestroy();
    }

    @Override
    public void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        mapView.onSaveInstanceState(outState);
    }
}
