package ru.study.ping;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import java.util.UUID;

@RunWith(AndroidJUnit4.class)
public class ChatTest {
    private ChatDb db;
    private Context context;
    private String file;
    private int a, b;

    @Before public void setup() throws Exception {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        file = "test_" + UUID.randomUUID() + ".db";
        db = new ChatDb(context, file);
        a = db.auth("Андрей", "test123", true);
        b = db.auth("Давид", "test456", true);
    }

    @After public void cleanup() {
        db.close();
        context.deleteDatabase(file);
    }

    @Test public void login() throws Exception {
        assertEquals(a, db.auth("андрей", "test123", false));
        try { db.auth("Андрей", "badpass", false); fail(); }
        catch (IllegalArgumentException expected) { }
        try { db.auth("АНДРЕЙ", "test123", true); fail(); }
        catch (IllegalArgumentException expected) { }
    }

    @Test public void dialog() throws Exception {
        db.change(a, b, "send", 0, "Привет");
        int id = db.messages(b, a).getJSONObject(0).getInt("id");
        db.change(a, b, "edit", id, "Новый текст");
        db.close();
        db = new ChatDb(context, file);
        assertEquals("Новый текст", db.messages(b, a).getJSONObject(0).getString("body"));
        db.change(a, b, "delete", id, "");
        assertEquals(0, db.messages(b, a).length());
    }

    @Test public void onlyAuthor() throws Exception {
        int c = db.auth("Иван", "test789", true);
        db.change(a, b, "send", 0, "Тест");
        assertEquals(0, db.messages(c, a).length());
        int id = db.messages(b, a).getJSONObject(0).getInt("id");
        for (String action : new String[]{"edit", "delete"}) {
            try { db.change(b, a, action, id, "Правка"); fail(); }
            catch (IllegalArgumentException expected) { }
        }
        assertEquals("Тест", db.messages(a, b).getJSONObject(0).getString("body"));
    }

    @Test public void previewAndTime() throws Exception {
        db.change(a, b, "send", 0, "Проверка");
        long sent = db.messages(b, a).getJSONObject(0).getLong("time");
        assertTrue(sent > 0);
        int id = db.messages(a,b).getJSONObject(0).getInt("id");
        db.change(a, b, "edit", id, "Правка");
        assertEquals(sent, db.messages(a,b).getJSONObject(0).getLong("time"));
        assertEquals("Правка", db.users(b).getJSONObject(0).getString("preview"));
        db.change(a, b, "delete", id, "");
        assertEquals("", db.users(b).getJSONObject(0).getString("preview"));
    }

    @Test public void invalidMessages() throws Exception {
        for (String value : new String[]{"", "  ", "\u00A0", new String(new char[1001]).replace((char)0,'x')}) {
            try { db.change(a, b, "send", 0, value); fail(); }
            catch (IllegalArgumentException expected) { }
        }
        try { db.change(a, a, "send", 0, "Тест"); fail(); }
        catch (IllegalArgumentException expected) { }
        assertEquals(0, db.messages(a,b).length());
    }
}
