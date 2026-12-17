package com.example.shouwang.db;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

/**
 * 轨迹点的读写。DAO = Data Access Object，
 * 把「SQL 长什么样」关在这个类里，界面代码只调用方法。
 */
public class TrackDao {

    private final DbHelper helper;

    public TrackDao(Context context) {
        // 用 ApplicationContext，避免 Activity 销毁后还持有它造成内存泄漏
        this.helper = new DbHelper(context.getApplicationContext());
    }

    /** 插入一个轨迹点，返回自增主键 */
    public long insert(double lat, double lng, float accuracy, float speed, long time) {
        SQLiteDatabase db = helper.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("latitude", lat);
        cv.put("longitude", lng);
        cv.put("accuracy", accuracy);
        cv.put("speed", speed);
        cv.put("time", time);
        return db.insert(DbHelper.T_TRACK, null, cv);
    }

    /** 总共有多少个点 */
    public int count() {
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + DbHelper.T_TRACK, null);
        int n = 0;
        if (c.moveToFirst()) {
            n = c.getInt(0);
        }
        c.close();
        return n;
    }

    /**
     * 取某个时间点之后的所有轨迹点，按时间升序。
     *
     * 为什么用 parameterized query（传 ? 占位再 bind）而不是拼字符串：
     * 拼字符串会带来 SQL 注入，而且时间戳是数字，没有引号拼错的余地。
     * 教材里讲 SQLite 那一章专门强调过这一点。
     */
    public java.util.List<com.example.shouwang.model.TrackPoint> querySince(long sinceTime) {
        SQLiteDatabase db = helper.getReadableDatabase();
        java.util.List<com.example.shouwang.model.TrackPoint> list = new java.util.ArrayList<>();
        Cursor c = db.rawQuery(
                "SELECT latitude, longitude, time FROM " + DbHelper.T_TRACK +
                        " WHERE time >= ? ORDER BY time ASC",
                new String[]{String.valueOf(sinceTime)});
        while (c.moveToNext()) {
            list.add(new com.example.shouwang.model.TrackPoint(
                    c.getDouble(0), c.getDouble(1), c.getLong(2)));
        }
        c.close();
        return list;
    }

    /** 删掉全部轨迹点（设置里的"清空轨迹"用） */
    public void deleteAll() {
        helper.getWritableDatabase().delete(DbHelper.T_TRACK, null, null);
    }

    public void close() {
        helper.close();
    }
}
