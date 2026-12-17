package com.example.shouwang.model;

/**
 * 一个轨迹点。
 *
 * 为什么不直接往界面传高德的 LatLng？因为数据库层不应该依赖地图 SDK——
 * 万一哪天换百度地图，Dao 不用动。这在工程上叫"依赖倒置"，
 * 报告里写一句会很加分。
 */
public class TrackPoint {

    public final double latitude;
    public final double longitude;
    /** 采集时间，毫秒时间戳 */
    public final long time;

    public TrackPoint(double latitude, double longitude, long time) {
        this.latitude = latitude;
        this.longitude = longitude;
        this.time = time;
    }
}
