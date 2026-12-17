package com.example.shouwang.notify;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.example.shouwang.MainActivity;

/**
 * 通知的统一出口。
 *
 * 三个要点（写报告可以直接引用）：
 * 1) Android 8.0（API 26）起，通知必须挂在「渠道」(Channel) 上，且渠道一旦创建就不能改重要性，
 *    想改只能换一个新 id 的渠道。
 * 2) Android 13（API 33）起，发通知需要运行时权限 POST_NOTIFICATIONS，
 *    用户拒绝后通知会被系统静默丢弃——必须在代码里自己判断，否则永远不知道自己"发成功"了。
 * 3) 小图标必须用纯白剪影的 drawable，否则在部分机型上显示成白方块。
 */
public class NotificationHelper {

    private static final String TAG = "NotificationHelper";

    /** 渠道 id：一个 App 可以有多条渠道，用户能按渠道单独关掉 */
    public static final String CHANNEL_ID = "fence_alert";
    private static final String CHANNEL_NAME = "围栏告警";

    /** 前台服务的常驻通知单独一条渠道：用户可以把"守护中"静音，但保留告警 */
    public static final String CHANNEL_SERVICE = "service_running";
    private static final String CHANNEL_SERVICE_NAME = "守护运行中";

    /** 创建通知渠道。重复调用是安全的，系统只会保留第一次的定义。 */
    public static void createChannel(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("围栏越界与返回的即时提醒");
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (nm != null) {
                nm.createNotificationChannel(channel);
            }
        }
    }

    /** 发一条通知。id 相同会覆盖上一条，所以用围栏 id 当通知 id。 */
    public static void show(Context context, int id, String title, String content) {
        createChannel(context);

        // Android 13+ 必须先拿到 POST_NOTIFICATIONS，否则 notify() 什么都不会发生
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "没有通知权限，跳过发送：" + title);
            return;
        }

        // 点通知回到 App
        Intent intent = new Intent(context, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(context, 0, intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle(title)
                .setContentText(content)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(content))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi);

        try {
            NotificationManagerCompat.from(context).notify(id, builder.build());
            Log.d(TAG, "通知已发送：" + title);
        } catch (SecurityException e) {
            // 极少数机型在权限被撤销的瞬间会抛这个
            Log.e(TAG, "通知发送失败", e);
        }
    }

    /**
     * 前台服务要挂一条「常驻通知」，否则系统会直接把服务杀掉。
     * 重要性用 LOW：它是"我在工作"的凭证，不是打扰，不该发声音。
     */
    public static NotificationCompat.Builder runningBuilder(Context context) {
        ensureServiceChannel(context);

        Intent intent = new Intent(context, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(context, 0, intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        return new NotificationCompat.Builder(context, CHANNEL_SERVICE)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle("守望正在守护")
                .setContentText("正在持续定位并判断围栏")
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)          // 用户不能随手划掉
                .setContentIntent(pi);
    }

    private static void ensureServiceChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_SERVICE, CHANNEL_SERVICE_NAME, NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("守护运行期间的常驻通知，可单独静音");
        channel.setShowBadge(false);
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.createNotificationChannel(channel);
        }
    }
}
