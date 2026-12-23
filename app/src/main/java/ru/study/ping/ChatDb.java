package ru.study.ping;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import org.json.JSONArray;
import org.json.JSONObject;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Locale;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public class ChatDb extends SQLiteOpenHelper {
    public ChatDb(Context context) {
        this(context, "ping_mobile.db");
    }

    ChatDb(Context context, String filename) {
        super(context, filename, null, 2);
    }

    @Override public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE users(id INTEGER PRIMARY KEY, name TEXT NOT NULL, " +
                "login TEXT UNIQUE NOT NULL, salt BLOB NOT NULL, hash BLOB NOT NULL)");
        db.execSQL("CREATE TABLE messages(id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "author INTEGER NOT NULL REFERENCES users(id), " +
                "recipient INTEGER NOT NULL REFERENCES users(id), " +
                "body TEXT NOT NULL, edited INTEGER NOT NULL DEFAULT 0, " +
                "sent_at INTEGER NOT NULL DEFAULT 0, CHECK(author <> recipient))");
        db.execSQL("CREATE INDEX dialog ON messages(author,recipient,id)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // В старой версии время не записывалось. Ноль означает, что оно неизвестно.
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE messages ADD COLUMN sent_at INTEGER NOT NULL DEFAULT 0");
            db.execSQL("CREATE INDEX dialog ON messages(author,recipient,id)");
        }
    }

    private byte[] hash(String password, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 120000, 256);
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
    }

    public int auth(String name, String password, boolean register) throws Exception {
        name = name.trim();
        if (!name.matches("[\\p{L}0-9_-]{2,24}"))
            throw new IllegalArgumentException("Логин — от 2 до 24 букв, цифр, дефисов или подчёркиваний");
        if (password.length() < 6 || password.length() > 128 || password.trim().isEmpty())
            throw new IllegalArgumentException("Пароль — от 6 до 128 символов");
        SQLiteDatabase db = getWritableDatabase();
        String login = name.toLowerCase(Locale.ROOT);
        if (register) {
            byte[] salt = new byte[16];
            new SecureRandom().nextBytes(salt);
            ContentValues row = new ContentValues();
            row.put("name", name);
            row.put("login", login);
            row.put("salt", salt);
            row.put("hash", hash(password, salt));
            long id = db.insertWithOnConflict("users", null, row, SQLiteDatabase.CONFLICT_IGNORE);
            if (id == -1) throw new IllegalArgumentException("Логин занят");
            return (int) id;
        }
        try (Cursor c = db.rawQuery("SELECT id,salt,hash FROM users WHERE login=?", args(login))) {
            if (c.moveToFirst() && MessageDigest.isEqual(c.getBlob(2), hash(password, c.getBlob(1))))
                return c.getInt(0);
        }
        throw new IllegalArgumentException("Неверный логин или пароль");
    }

    private String[] args(Object... values) {
        String[] result = new String[values.length];
        for (int i = 0; i < values.length; i++) result[i] = String.valueOf(values[i]);
        return result;
    }

    public JSONArray users(int me) throws Exception {
        JSONArray list = new JSONArray();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT u.id,u.name,m.body,m.author,m.sent_at FROM users u " +
                "LEFT JOIN messages m ON m.id=(SELECT MAX(id) FROM messages WHERE " +
                "(author=? AND recipient=u.id) OR (author=u.id AND recipient=?)) " +
                "WHERE u.id<>? ORDER BY m.id DESC,u.id", args(me, me, me))) {
            while (c.moveToNext())
                list.put(new JSONObject().put("id", c.getInt(0)).put("name", c.getString(1))
                        .put("preview", c.isNull(2) ? "" : c.getString(2))
                        .put("mine", c.getInt(3) == me).put("time", c.getLong(4)));
        }
        return list;
    }

    public JSONArray messages(int me, int peer) throws Exception {
        JSONArray list = new JSONArray();
        String sql = "SELECT id,author,body,edited,sent_at FROM messages WHERE " +
                "(author=? AND recipient=?) OR (author=? AND recipient=?) ORDER BY id";
        try (Cursor c = getReadableDatabase().rawQuery(sql, args(me, peer, peer, me))) {
            while (c.moveToNext())
                list.put(new JSONObject().put("id", c.getInt(0)).put("mine", c.getInt(1) == me)
                        .put("body", c.getString(2)).put("edited", c.getInt(3) != 0).put("time", c.getLong(4)));
        }
        return list;
    }

    public void change(int me, int peer, String action, int id, String text) {
        SQLiteDatabase db = getWritableDatabase();
        text = text.replace('\u00a0', ' ').trim();
        if (peer <= 0 || peer == me) throw new IllegalArgumentException("Выбери собеседника");
        if (!action.equals("delete") && (text.isEmpty() || text.length() > 1000 || text.matches("[\\p{Z}\\s]+")))
            throw new IllegalArgumentException("Введи от 1 до 1000 символов");
        ContentValues row = new ContentValues();
        row.put("body", text);
        String where = "id=? AND author=? AND recipient=?";
        String[] params = args(id, me, peer);
        int count;
        switch (action) {
            case "send":
                row.put("sent_at", System.currentTimeMillis());
                row.put("author", me);
                row.put("recipient", peer);
                db.insertOrThrow("messages", null, row);
                return;
            case "edit":
                row.put("edited", 1);
                count = db.update("messages", row, where, params);
                break;
            case "delete":
                count = db.delete("messages", where, params);
                break;
            default:
                throw new IllegalArgumentException("Неизвестная команда");
        }
        if (count == 0) throw new IllegalArgumentException("Сообщение чужое или уже удалено");
    }
}
