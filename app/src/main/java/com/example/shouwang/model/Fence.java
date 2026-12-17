package com.example.shouwang.model;

/** 一个电子围栏：中心点 + 半径 */
public class Fence {

    public long id;
    public String name;
    public double latitude;
    public double longitude;
    public int radius;          // 米
    public boolean enabled;
    public long createdAt;

    public Fence() {
    }

    public Fence(String name, double latitude, double longitude, int radius) {
        this.name = name;
        this.latitude = latitude;
        this.longitude = longitude;
        this.radius = radius;
        this.enabled = true;
        this.createdAt = System.currentTimeMillis();
    }
}
