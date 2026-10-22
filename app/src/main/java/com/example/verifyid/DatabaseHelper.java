package com.example.verifyid;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.List;

public class DatabaseHelper extends SQLiteOpenHelper {

    private static final String DATABASE_NAME = "verifyid.db";
    private static final int DATABASE_VERSION = 1;

    public static final String TABLE_HISTORY = "history";
    public static final String COLUMN_ID = "id";
    public static final String COLUMN_DOCUMENT = "document";
    public static final String COLUMN_DATE = "date";
    public static final String COLUMN_SCORE = "score";
    public static final String COLUMN_STATUS = "status";

    public static class HistoryRecord {
        public long id;
        public String document;
        public String date;
        public int score;
        public String status;

        public HistoryRecord(long id, String document, String date, int score, String status) {
            this.id = id;
            this.document = document;
            this.date = date;
            this.score = score;
            this.status = status;
        }
    }

    public DatabaseHelper(Context context) {
        super(context, DATABASE_NAME, null, DATABASE_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        String createTable = "CREATE TABLE " + TABLE_HISTORY + " (" +
                COLUMN_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, " +
                COLUMN_DOCUMENT + " TEXT, " +
                COLUMN_DATE + " TEXT, " +
                COLUMN_SCORE + " INTEGER, " +
                COLUMN_STATUS + " TEXT)";
        db.execSQL(createTable);

        // Seed initial history data
        insertRecord(db, "PAN Card", "28 Sep 2026", 96, "Verified");
        insertRecord(db, "Aadhaar Card", "24 Sep 2026", 98, "Verified");
        insertRecord(db, "Passport", "18 Sep 2026", 68, "Needs Review");
        insertRecord(db, "Driving License", "12 Sep 2026", 32, "Rejected");
    }

    private void insertRecord(SQLiteDatabase db, String doc, String date, int score, String status) {
        ContentValues values = new ContentValues();
        values.put(COLUMN_DOCUMENT, doc);
        values.put(COLUMN_DATE, date);
        values.put(COLUMN_SCORE, score);
        values.put(COLUMN_STATUS, status);
        db.insert(TABLE_HISTORY, null, values);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_HISTORY);
        onCreate(db);
    }

    public long addVerification(String document, String date, int score, String status) {
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(COLUMN_DOCUMENT, document);
        values.put(COLUMN_DATE, date);
        values.put(COLUMN_SCORE, score);
        values.put(COLUMN_STATUS, status);
        return db.insert(TABLE_HISTORY, null, values);
    }

    public List<HistoryRecord> getAllHistory() {
        List<HistoryRecord> list = new ArrayList<>();
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor = db.rawQuery("SELECT * FROM " + TABLE_HISTORY + " ORDER BY " + COLUMN_ID + " DESC", null);
        if (cursor.moveToFirst()) {
            do {
                long id = cursor.getLong(cursor.getColumnIndexOrThrow(COLUMN_ID));
                String doc = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_DOCUMENT));
                String date = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_DATE));
                int score = cursor.getInt(cursor.getColumnIndexOrThrow(COLUMN_SCORE));
                String status = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_STATUS));
                list.add(new HistoryRecord(id, doc, date, score, status));
            } while (cursor.moveToNext());
        }
        cursor.close();
        return list;
    }
}
