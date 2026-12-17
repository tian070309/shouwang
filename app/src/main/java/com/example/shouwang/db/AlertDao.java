package com.example.shouwang.db;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

/**
 * 告警记录的读写。
 *
 * 这张表的意义：通知弹出来 3 秒就划走了，短信发出去就沉底了，
 * 只有数据库能回答"上个星期三下午，孩子到底出去了几次"。
 * 这是"记录型应用"和"玩具应用"的分水岭。
 */
public class AlertDao {

    private final DbHelper helper;

    public AlertDao(Context context) {
        this.helper = new DbHelper(context.getApplicationContext());
    }

    /**
     * 记一条告警。
     *
     * @param type    "OUT" 越界 / "IN" 返回
     * @param fenceId 哪个围栏
     * @param smsSent 短信是否成功发出（0/1），后面排查"到底发没发"就靠这一列
     */
    public long insert(String type, long fenceId, double lat, double lng,
                       long time, boolean smsSent) {
        SQLiteDatabase db = helper.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("type", type);
        cv.put("fence_id", fenceId);
        cv.put("latitude", lat);
        cv.put("longitude", lng);
        cv.put("time", time);
        cv.put("sms_sent", smsSent ? 1 : 0);
        return db.insert(DbHelper.T_ALERT, null, cv);
    }

    /** 总共多少条告警 */
    public int count() {
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + DbHelper.T_ALERT, null);
        int n = 0;
        if (c.moveToFirst()) {
            n = c.getInt(0);
        }
        c.close();
        return n;
    }

    public void close() {
        helper.close();
    }
}
