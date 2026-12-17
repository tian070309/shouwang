package com.example.shouwang.util;

import com.example.shouwang.model.TrackPoint;

import java.util.List;

/**
 * 轨迹计算工具。
 *
 * 这里只有一个方法，留给你写——因为它是"核心逻辑"，不是样板代码。
 *
 * ============ 你要做的事 ============
 * 算出这一串点连起来一共多少米（总里程）。
 *
 * 思路：相邻两个点算一次球面距离，累加起来。
 * 单次距离的公式你在 FenceEvaluator 里已经写过一遍了（Haversine），
 * 直接照抄那个公式即可，注意这里要「循环累加」：
 *
 *   double total = 0;
 *   for (int i = 1; i < points.size(); i++) {
 *       TrackPoint a = points.get(i - 1);
 *       TrackPoint b = points.get(i);
 *       // 用 a 和 b 算一次距离，累加到 total
 *   }
 *   return total;
 *
 * 提示：
 *   - Math.toRadians(角度) 把角度换算成弧度；
 *   - 地球半径取 6371000 米；
 *   - points 少于 2 个时直接返回 0，否则循环里 get(i-1) 会越界。
 *
 * 为什么这个指标有意义：围栏只能告诉你"出没出去"，
 * 而总里程是"今天活动了多少"——老人一天只走了 50 米，本身就是异常信号。
 */
public class TrackUtil {

    /**
     * @param points 按时间升序排列的轨迹点
     * @return 总里程，单位米
     */
    private static final double MAX_JUMP_METERS = 100;

    public static double totalMeters(List<TrackPoint> points) {
        if (points == null || points.size() < 2) {
            return 0;
        }

        double total = 0;
        for (int i = 1; i < points.size(); i++) {
            TrackPoint a = points.get(i - 1);
            TrackPoint b = points.get(i);

            double dLat = Math.toRadians(b.latitude - a.latitude);
            double dLng = Math.toRadians(b.longitude - a.longitude);

            double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                    + Math.cos(Math.toRadians(a.latitude))
                    * Math.cos(Math.toRadians(b.latitude))
                    * Math.sin(dLng / 2) * Math.sin(dLng / 2);

            double c = 2 * Math.atan2(Math.sqrt(h), Math.sqrt(1 - h));
            double d = 6371000 * c;

            if (d > MAX_JUMP_METERS) {
                continue;
            }
            total += d;
        }
        return total;
    }
}
