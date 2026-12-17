package com.example.shouwang.location;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import com.example.shouwang.model.Fence;

import java.util.HashMap;
import java.util.Map;

/**
 * 围栏判定器：每来一个定位点，判断「在圈内还是圈外」。
 *
 * 两个难点：
 * 1) 距离怎么算 —— 球面上两点距离（Haversine 公式）
 * 2) 怎么不抖 —— 定位精度只有 30 米，站在圈边上会来回跳，
 *    必须「连续多次判定一致」才承认状态真的变了
 *
 * 第三个坑（后来才发现的）：confirmedState 只存在内存里。
 * Activity 一旦销毁重建（切后台、被系统回收、旋转屏幕），Map 就归零，
 * 于是「本来已经在圈外」的状态被当成「圈内」，下一次定位立刻又判一次
 * 「越界」——这就是「一放后台就反复弹通知」的根因。
 * 所以状态必须落盘：restore() 在 onCreate 时读，persist() 在每次翻转后写。
 */
public class FenceEvaluator {

    private static final String TAG = "FenceEvaluator";

    /** 状态持久化文件名 */
    private static final String PREF_NAME = "fence_state";

    /** 连续多少次判定一致，才承认状态真的变了 */
    public static final int CONFIRM_COUNT = 3;

    /** 滞回带（米）：防止在半径线上反复横跳 */
    public static final double HYSTERESIS_METERS = 30;

    public static final int INSIDE = 0;
    public static final int OUTSIDE = 1;

    /** 每个围栏当前的「候选状态」和「连续次数」 */
    private final Map<Long, Integer> candidateState = new HashMap<>();
    private final Map<Long, Integer> candidateCount = new HashMap<>();

    /** 每个围栏当前「已确认的状态」 */
    private final Map<Long, Integer> confirmedState = new HashMap<>();

    /**
     * 每来一个定位点调用一次。
     *
     * @return 本次是否发生了「确认的状态翻转」（圈内→圈外，或圈外→圈内）
     */
    public boolean update(Fence fence, double lat, double lng) {

        // ===================== 距离计算（Haversine） =====================
        // 地球半径 R = 6371000 米；先算经纬度差，再套公式。
        double dLat = Math.toRadians(lat - fence.latitude);
        double dLng = Math.toRadians(lng - fence.longitude);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
               + Math.cos(Math.toRadians(fence.latitude))
                    * Math.cos(Math.toRadians(lat))
                    * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        double distance = 6371000 * c;

        int confirmed = confirmedState.getOrDefault(fence.id, INSIDE);

        // ===================== 带滞回的判断 =====================
        // 当前确认在【圈内】：得离得足够远，才算出圈
        // 当前确认在【圈外】：得回到足够靠里，才算回来
        boolean outside;
        if (confirmed == INSIDE) {
            outside = distance > fence.radius + HYSTERESIS_METERS;
        } else {
            outside = distance > fence.radius - HYSTERESIS_METERS;
        }

        int state = outside ? OUTSIDE : INSIDE;
        Log.d(TAG, "围栏「" + fence.name + "」距离 " + String.format("%.1f", distance)
                + " 米，半径 " + fence.radius + " 米 → " + (state == OUTSIDE ? "圈外" : "圈内"));

        // ===================== 下面不用改 =====================
        int cand = candidateState.getOrDefault(fence.id, confirmed);
        int count = candidateCount.getOrDefault(fence.id, 0);

        if (state == cand) {
            count++;
        } else {
            cand = state;
            count = 1;
        }
        candidateState.put(fence.id, cand);
        candidateCount.put(fence.id, count);

        if (cand != confirmed && count >= CONFIRM_COUNT) {
            confirmedState.put(fence.id, cand);
            candidateCount.put(fence.id, 0);
            Log.d(TAG, "围栏「" + fence.name + "」翻转 → "
                    + (cand == OUTSIDE ? "圈外" : "圈内")
                    + "，距离 " + String.format("%.1f", distance) + " 米");
            return true;
        }

        return false;
    }

    /** 查某个围栏当前确认的状态 */
    public int getConfirmedState(long fenceId) {
        return confirmedState.getOrDefault(fenceId, INSIDE);
    }

    // ==================== 状态持久化 ====================

    /** 从 SharedPreferences 恢复上次确认的每个围栏状态（Activity 重建后调用） */
    public void restore(Context context) {
        confirmedState.clear();
        candidateState.clear();
        candidateCount.clear();

        SharedPreferences sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        for (Map.Entry<String, ?> e : sp.getAll().entrySet()) {
            Object v = e.getValue();
            if (!(v instanceof Integer)) {
                continue;
            }
            try {
                confirmedState.put(Long.parseLong(e.getKey()), (Integer) v);
            } catch (NumberFormatException ignore) {
                // key 不是数字说明是被污染的旧数据，跳过即可
            }
        }
        Log.d(TAG, "恢复围栏状态: " + confirmedState.size() + " 个");
    }

    /** 把当前确认状态写回 SharedPreferences（每次翻转后调用） */
    public void persist(Context context) {
        SharedPreferences.Editor ed = context
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .clear();
        for (Map.Entry<Long, Integer> e : confirmedState.entrySet()) {
            ed.putInt(String.valueOf(e.getKey()), e.getValue());
        }
        ed.apply();
    }

    /** 围栏被全部删除时清空内存与磁盘上的状态 */
    public void reset(Context context) {
        confirmedState.clear();
        candidateState.clear();
        candidateCount.clear();
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().clear().apply();
    }
}
