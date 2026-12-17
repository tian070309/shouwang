package com.example.shouwang.db;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/**
 * 数据库总入口：负责建库、建表、升级。
 * 对应教材「数据存储」章节的 SQLiteOpenHelper 用法。
 */
public class DbHelper extends SQLiteOpenHelper {

    private static final String DB_NAME = "shouwang.db";
    private static final int DB_VERSION = 1;

    public static final String T_FENCE = "fence";
    public static final String T_TRACK = "track_point";
    public static final String T_ALERT = "alert";
    public static final String T_CONTACT = "contact";

    public DbHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        // 围栏
        db.execSQL("CREATE TABLE " + T_FENCE + " (" +
                "_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "name TEXT NOT NULL," +
                "latitude REAL NOT NULL," +
                "longitude REAL NOT NULL," +
                "radius INTEGER NOT NULL," +
                "enabled INTEGER DEFAULT 1," +
                "created_at INTEGER)");

        // 轨迹点
        db.execSQL("CREATE TABLE " + T_TRACK + " (" +
                "_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "latitude REAL NOT NULL," +
                "longitude REAL NOT NULL," +
                "accuracy REAL," +
                "speed REAL," +
                "time INTEGER NOT NULL)");

        // 告警记录
        db.execSQL("CREATE TABLE " + T_ALERT + " (" +
                "_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "type TEXT," +
                "fence_id INTEGER," +
                "latitude REAL," +
                "longitude REAL," +
                "time INTEGER," +
                "sms_sent INTEGER DEFAULT 0)");

        // 紧急联系人
        db.execSQL("CREATE TABLE " + T_CONTACT + " (" +
                "_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "name TEXT," +
                "phone TEXT NOT NULL," +
                "is_primary INTEGER DEFAULT 0)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // 课程阶段直接重建；正式产品要做数据迁移，不能这么干
        db.execSQL("DROP TABLE IF EXISTS " + T_FENCE);
        db.execSQL("DROP TABLE IF EXISTS " + T_TRACK);
        db.execSQL("DROP TABLE IF EXISTS " + T_ALERT);
        db.execSQL("DROP TABLE IF EXISTS " + T_CONTACT);
        onCreate(db);
    }
}
