package com.example.shouwang.sms;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.telephony.SmsManager;
import android.util.Log;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

import com.example.shouwang.model.Fence;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

/**
 * 给紧急联系人发短信。
 *
 * 为什么是短信而不是推送：
 * 推送要服务器 + 对方装 App，家里老人的子女未必会装；
 * 短信只要有信号就能收到，点开就是地图，这是这个项目最"落地"的一环。
 *
 * 调试记录：vivo 上首版用 getSystemService(SmsManager.class) 拿实例，
 * 调 sendMultipartTextMessage 既不报错也不发出去（短信库里查不到，对方也收不到）。
 * 换成 SmsManager.getDefault() 后正常。国产 ROM 对按订阅号取的实例有兼容问题，
 * 这里统一走 getDefault()，并且把失败原因存进 lastError，方便界面上直接看到。
 */
public class SmsSender {

    private static final String TAG = "SmsSender";

    /** 最近一次发送失败的原因，界面上可以 Toast 出来（没有日志也能排查） */
    public static String lastError = "";

    /**
     * 拼短信内容。
     * 关键是高德的 URI API：对方手机不用装高德 App，点链接会打开网页版地图并直接标点。
     * 格式固定为 position=经度,纬度 —— 注意是「经度在前」，写反了会定位到南极。
     */
    public static String buildMessage(Fence fence, double lat, double lng, boolean outside) {
        String time = new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date());
        String status = outside ? "越出了围栏" : "已回到围栏";
        String url = "https://uri.amap.com/marker?position=" + lng + "," + lat
                + "&name=" + fence.name
                + "&src=shouwang&coordinate=gaode&callnative=0";

        return "【守望】" + time + "，" + fence.name + status
                + "。当前位置 " + String.format(Locale.CHINA, "%.5f,%.5f", lat, lng)
                + "，点击查看： " + url;
    }

    /** 真正发送。返回是否发射成功（不代表对方已收到）。 */
    public static boolean send(Context context, String phone, String message) {
        boolean ok = sendInternal(context, phone, message);
        // 这个机型抓不到 App 日志（logcat 里查不到自己的 TAG），
        // 所以把每次发送的结果落到 SharedPreferences，用 adb 就能读出来。
        mark(context, (ok ? "OK" : "FAIL(" + lastError + ")") + " -> " + phone);
        return ok;
    }

    private static void mark(Context context, String line) {
        String time = new SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(new Date());
        context.getSharedPreferences("sms_debug", Context.MODE_PRIVATE)
                .edit()
                .putString("last", time + " " + line)
                .commit();
    }

    private static boolean sendInternal(Context context, String phone, String message) {
        lastError = "";

        if (phone == null || phone.trim().isEmpty()) {
            lastError = "没有紧急联系人";
            Log.w(TAG, lastError);
            return false;
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS)
                != PackageManager.PERMISSION_GRANTED) {
            lastError = "没有 SEND_SMS 权限";
            Log.w(TAG, lastError);
            return false;
        }
        // 分段发送要查 SIM 分组标识，系统会顺手校验 READ_PHONE_STATE
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE)
                != PackageManager.PERMISSION_GRANTED) {
            lastError = "没有 READ_PHONE_STATE 权限（短信分组需要）";
            Log.w(TAG, lastError);
            return false;
        }

        try {
            SmsManager sms = SmsManager.getDefault();
            if (sms == null) {
                lastError = "SmsManager 为 null";
                Log.e(TAG, lastError);
                return false;
            }

            // 中文短信一条最多 70 字，超了必须分段，否则会被截断
            ArrayList<String> parts = sms.divideMessage(message);
            try {
                sms.sendMultipartTextMessage(phone.trim(), null, parts, null, null);
            } catch (SecurityException e) {
                // vivo / MTK 机型上的坑：分段发送要先查 SIM 的分组信息
                // （getGroupIdLevel1），没有电话状态权限就直接抛 SecurityException，
                // 表现是「点了发送没反应、也收不到」。
                // 退化成逐条发，每条独立走 sendTextMessage，不需要分组信息。
                Log.w(TAG, "分段发送被系统拦下，改为逐条发送：" + e.getMessage());
                for (String part : parts) {
                    sms.sendTextMessage(phone.trim(), null, part, null, null);
                }
            }

            Log.d(TAG, "短信已发射 → " + phone + "，共 " + parts.size() + " 段");
            return true;
        } catch (Throwable e) {
            lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
            Log.e(TAG, "短信发送异常 " + lastError, e);
            return false;
        }
    }

    /**
     * 设置页里的「发测试短信」：用一条假围栏数据拼消息，验证短信链路是否通。
     * 这条路径不依赖有没有建围栏，也不依赖人是否真的走出去了。
     */
    public static boolean sendTest(Context context, String phone) {
        Fence fake = new Fence("测试围栏", 30.87206, 120.00545, 100);
        String msg = buildMessage(fake, 30.87206, 120.00545, true);
        boolean ok = send(context, phone, msg);
        Toast.makeText(context,
                ok ? "测试短信已发出，看看手机短信" : "发送失败：" + lastError,
                Toast.LENGTH_LONG).show();
        return ok;
    }
}
