package com.home.englishstudy;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

public class NoteStore extends SQLiteOpenHelper {
    private static final String DB_NAME = "study_notes.db";
    private static final int DB_VER = 1;

    public static class Note {
        public long id;
        public long createdAt;
        public String mode;       // "zh2en", "en_fix", "shadow"
        public String userText;
        public String englishText;
        public String altEnglish;
        public String feedback;
        public String audioPath;
        public boolean mastered;
    }

    public NoteStore(Context context) {
        super(context.getApplicationContext(), DB_NAME, null, DB_VER);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE notes (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "created_at INTEGER NOT NULL," +
                "mode TEXT NOT NULL," +
                "user_text TEXT NOT NULL," +
                "english_text TEXT NOT NULL," +
                "alt_english TEXT," +
                "feedback TEXT," +
                "audio_path TEXT," +
                "mastered INTEGER NOT NULL DEFAULT 0" +
                ")");
        db.execSQL("CREATE INDEX idx_notes_created ON notes(created_at DESC)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
    }

    public long insert(Note n) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("created_at", n.createdAt > 0 ? n.createdAt : System.currentTimeMillis());
        cv.put("mode", n.mode == null ? "zh2en" : n.mode);
        cv.put("user_text", n.userText == null ? "" : n.userText);
        cv.put("english_text", n.englishText == null ? "" : n.englishText);
        cv.put("alt_english", n.altEnglish == null ? "" : n.altEnglish);
        cv.put("feedback", n.feedback == null ? "" : n.feedback);
        cv.put("audio_path", n.audioPath == null ? "" : n.audioPath);
        cv.put("mastered", n.mastered ? 1 : 0);
        long id = db.insert("notes", null, cv);
        n.id = id;
        return id;
    }

    public void updateAudioPath(long id, String path) {
        if (id <= 0) return;
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("audio_path", path == null ? "" : path);
        db.update("notes", cv, "id=?", new String[]{String.valueOf(id)});
    }

    public void setMastered(long id, boolean mastered) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("mastered", mastered ? 1 : 0);
        db.update("notes", cv, "id=?", new String[]{String.valueOf(id)});
    }

    public void delete(long id, String audioPath) {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("notes", "id=?", new String[]{String.valueOf(id)});
        if (audioPath != null && !audioPath.isEmpty()) {
            try {
                File f = new File(audioPath);
                if (f.exists()) f.delete();
            } catch (Exception ignored) {
            }
        }
    }

    public int countAll() {
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM notes", null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    public int countToday() {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        long start = cal.getTimeInMillis();
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM notes WHERE created_at >= ?", new String[]{String.valueOf(start)})) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    public List<Note> list(int filterMode, String query) {
        return listPage(filterMode, query, 0, 0);
    }

    public List<Note> listPage(int filterMode, String query, int offset, int size) {
        // filterMode: 0=all, 1=unmastered, 2=mastered
        SQLiteDatabase db = getReadableDatabase();
        StringBuilder where = new StringBuilder("1=1");
        List<String> args = new ArrayList<>();
        if (filterMode == 1) {
            where.append(" AND mastered=0");
        } else if (filterMode == 2) {
            where.append(" AND mastered=1");
        }
        if (query != null && !query.trim().isEmpty()) {
            String like = "%" + query.trim() + "%";
            where.append(" AND (user_text LIKE ? OR english_text LIKE ? OR feedback LIKE ?)");
            args.add(like);
            args.add(like);
            args.add(like);
        }
        List<Note> list = new ArrayList<>();
        try (Cursor c = db.query("notes", null, where.toString(),
                args.toArray(new String[0]), null, null, "created_at DESC, id DESC",
                size > 0 ? size + " OFFSET " + offset : null)) {
            while (c.moveToNext()) {
                Note n = new Note();
                n.id = c.getLong(c.getColumnIndexOrThrow("id"));
                n.createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"));
                n.mode = c.getString(c.getColumnIndexOrThrow("mode"));
                n.userText = c.getString(c.getColumnIndexOrThrow("user_text"));
                n.englishText = c.getString(c.getColumnIndexOrThrow("english_text"));
                n.altEnglish = c.getString(c.getColumnIndexOrThrow("alt_english"));
                n.feedback = c.getString(c.getColumnIndexOrThrow("feedback"));
                n.audioPath = c.getString(c.getColumnIndexOrThrow("audio_path"));
                n.mastered = c.getInt(c.getColumnIndexOrThrow("mastered")) == 1;
                list.add(n);
            }
        }
        return list;
    }
}
