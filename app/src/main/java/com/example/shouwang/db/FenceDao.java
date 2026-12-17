package com.example.shouwang.db;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.example.shouwang.model.Fence;

import java.util.ArrayList;
import java.util.List;

/** 围栏的增删查 */
public class FenceDao {

    private final DbHelper helper;

    public FenceDao(Context context) {
        this.helper = new DbHelper(context.getApplicationContext());
    }

    public long insert(Fence fence) {
        SQLiteDatabase db = helper.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("name", fence.name);
        cv.put("latitude", fence.latitude);
        cv.put("longitude", fence.longitude);
        cv.put("radius", fence.radius);
        cv.put("enabled", fence.enabled ? 1 : 0);
        cv.put("created_at", fence.createdAt);
        long id = db.insert(DbHelper.T_FENCE, null, cv);
        fence.id = id;
        return id;
    }

    public List<Fence> queryAll() {
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor c = db.query(DbHelper.T_FENCE, null, null, null, null, null, "_id ASC");
        List<Fence> list = new ArrayList<>();
        while (c.moveToNext()) {
            Fence f = new Fence();
            f.id = c.getLong(c.getColumnIndexOrThrow("_id"));
            f.name = c.getString(c.getColumnIndexOrThrow("name"));
            f.latitude = c.getDouble(c.getColumnIndexOrThrow("latitude"));
            f.longitude = c.getDouble(c.getColumnIndexOrThrow("longitude"));
            f.radius = c.getInt(c.getColumnIndexOrThrow("radius"));
            f.enabled = c.getInt(c.getColumnIndexOrThrow("enabled")) == 1;
            f.createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"));
            list.add(f);
        }
        c.close();
        return list;
    }

    public int deleteAll() {
        SQLiteDatabase db = helper.getWritableDatabase();
        return db.delete(DbHelper.T_FENCE, null, null);
    }

    public void close() {
        helper.close();
    }
}
