package com.example.shouwang.db;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

/**
 * 紧急联系人。第一阶段只有一个人（is_primary=1），
 * 表结构已经支持多个，后面要扩展不用改库。
 */
public class ContactDao {

    private final DbHelper helper;

    public ContactDao(Context context) {
        this.helper = new DbHelper(context.getApplicationContext());
    }

    /** 保存主联系人；传空字符串表示清空。整体覆盖，保证只有一条主联系人。 */
    public void save(String phone) {
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete(DbHelper.T_CONTACT, null, null);
            if (phone != null && !phone.trim().isEmpty()) {
                ContentValues cv = new ContentValues();
                cv.put("name", "紧急联系人");
                cv.put("phone", phone.trim());
                cv.put("is_primary", 1);
                db.insert(DbHelper.T_CONTACT, null, cv);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** 取主联系人手机号，没有就返回空串（调用方不用判 null） */
    public String getPrimaryPhone() {
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor c = db.query(DbHelper.T_CONTACT, new String[]{"phone"},
                "is_primary = 1", null, null, null, "_id DESC", "1");
        String phone = "";
        if (c.moveToFirst()) {
            phone = c.getString(0);
        }
        c.close();
        return phone == null ? "" : phone;
    }

    public void close() {
        helper.close();
    }
}
