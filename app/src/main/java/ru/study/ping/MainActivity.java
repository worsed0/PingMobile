package ru.study.ping;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import android.view.WindowManager;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private ChatDb db;
    private PhoneServer server;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler timer = new Handler(Looper.getMainLooper());
    private LinearLayout root, rows;
    private ScrollView scroll;
    private EditText message;
    private int me, peer;
    private String myName, peerName, last;
    private boolean reading, visible;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        db = new ChatDb(this);
        root = column();
        root.setFitsSystemWindows(true);
        setContentView(root);
        loginScreen();
    }

    private LinearLayout column() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (12 * getResources().getDisplayMetrics().density);
        box.setPadding(p, p, p, p);
        return box;
    }

    private TextView text(LinearLayout parent, String value, int size) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setPadding(8, 12, 8, 12);
        parent.addView(view);
        return view;
    }

    private EditText field(LinearLayout parent, String hint, int max) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setSingleLine(true);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        parent.addView(input);
        return input;
    }

    private Button button(LinearLayout parent, String label, Runnable task) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(v -> task.run());
        parent.addView(b);
        return b;
    }

    private String clock(JSONObject item) {
        long time = item.optLong("time");
        if (time == 0) return "";
        return new SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(new Date(time));
    }

    private int dp(int size) {
        return Math.round(size * getResources().getDisplayMetrics().density);
    }

    private void note(String value) {
        Toast.makeText(this, value, Toast.LENGTH_SHORT).show();
    }

    private void loginScreen() {
        me = peer = 0;
        root.removeAllViews();
        LinearLayout form = column();
        ScrollView container = new ScrollView(this);
        container.addView(form);
        root.addView(container);
        text(form, "Пинг", 26);
        EditText name = field(form, "Логин", 24);
        EditText pass = field(form, "Пароль (от 6 символов)", 128);
        pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        CheckBox show = new CheckBox(this);
        show.setText("Показать пароль");
        show.setOnCheckedChangeListener((box, checked) -> {
            pass.setTransformationMethod(checked ? null : android.text.method.PasswordTransformationMethod.getInstance());
            pass.setSelection(pass.length());
        });
        form.addView(show);
        button(form, "Войти", () -> auth(form, name, pass, false));
        button(form, "Зарегистрироваться", () -> auth(form, name, pass, true));
        text(form, "Логин — 2–24 символа. Для демонстрации используй учебный пароль.", 15);
    }

    private void auth(LinearLayout form, EditText name, EditText pass, boolean register) {
        String login = name.getText().toString().trim();
        String password = pass.getText().toString();
        if (login.length() < 2) { name.setError("Нужно минимум 2 символа"); name.requestFocus(); return; }
        if (password.length() < 6) { pass.setError("Нужно минимум 6 символов"); pass.requestFocus(); return; }
        for (int i = 0; i < form.getChildCount(); i++) form.getChildAt(i).setEnabled(false);
        worker.execute(() -> {
            try {
                int id = db.auth(login, password, register);
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    me = id;
                    myName = login;
                    showScreen(0, "");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    for (int i = 0; i < form.getChildCount(); i++) form.getChildAt(i).setEnabled(true);
                    note(e instanceof IllegalArgumentException ? e.getMessage() : "Ошибка входа");
                });
            }
        });
    }

    // peer == 0 означает список пользователей, остальные значения — номер собеседника.
    private void showScreen(int id, String name) {
        peer = id;
        peerName = name;
        last = "";
        root.removeAllViews();
        if (peer == 0) {
            text(root, "Мой логин — " + myName, 20);
            button(root, "Выйти", () -> { stopSharing(); loginScreen(); });
            button(root, server == null ? "Подключить второй телефон" : "Отключить второй телефон",
                    this::toggleSharing);
            if (server != null) {
                text(root, "Только для доверенной Wi-Fi сети. Введи адрес в браузере второго телефона. Пинг не сворачивай.", 14);
                text(root, server.url(), 16).setTextIsSelectable(true);
            }
            text(root, "Собеседники", 20);
        } else {
            button(root, "← К списку", () -> showScreen(0, ""));
            text(root, peerName, 21);
        }

        scroll = new ScrollView(this);
        rows = column();
        scroll.addView(rows);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        if (peer != 0) {
            message = field(root, "Сообщение", 1000);
            message.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
            button(root, "Отправить", () -> change("send", 0, message.getText().toString()));
            message.setOnEditorActionListener((v, action, event) -> {
                if (event == null || event.getAction() == android.view.KeyEvent.ACTION_UP)
                    change("send", 0, v.getText().toString());
                return true;
            });
            text(root, "Нажми на своё сообщение, чтобы изменить или удалить.", 14);
        }
        refresh();
    }

    private void refresh() {
        if (me == 0 || reading || !visible) return;
        reading = true;
        int user = me, other = peer;
        LinearLayout target = rows;
        worker.execute(() -> {
            try {
                JSONArray data = other == 0 ? db.users(user) : db.messages(user, other);
                runOnUiThread(() -> {
                    reading = false;
                    if (isDestroyed() || me == 0) return;
                    if (target != rows) { refresh(); return; }
                    if (!data.toString().equals(last)) {
                        last = data.toString();
                        render(data);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> { reading = false; note("Ошибка чтения SQLite"); });
            }
        });
    }

    private void render(JSONArray data) {
        boolean follow = rows.getChildCount() == 0 || !scroll.canScrollVertically(1);
        rows.removeAllViews();
        if (data.length() == 0)
            text(rows, peer == 0 ? "Зарегистрируй второго пользователя" : "Напиши первое сообщение", 16);
        for (int i = 0; i < data.length(); i++) {
            JSONObject item = data.optJSONObject(i);
            int id = item.optInt("id");
            if (peer == 0) {
                String name = item.optString("name");
                String preview = item.optString("preview");
                String prefix = item.optBoolean("mine") ? "Я: " : "";
                String detail = preview.isEmpty() ? "Начать диалог" : prefix + preview.replace('\n', ' ');
                Button contact = button(rows, name + "   " + clock(item) + "\n" + detail, () -> showScreen(id, name));
                contact.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                contact.setMaxLines(2);
                contact.setEllipsize(TextUtils.TruncateAt.END);
            } else {
                boolean mine = item.optBoolean("mine");
                String body = item.optString("body");
                String label = (mine ? "Я" : peerName) + "   " + clock(item);
                if (item.optBoolean("edited")) label += " · изменено";
                if (mine) label += " · изменить";
                LinearLayout card = column();
                GradientDrawable background = new GradientDrawable();
                background.setCornerRadius(dp(12));
                background.setColor(mine ? 0xFFDCEBFF : 0xFFEDEFF2);
                card.setBackground(background);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
                params.gravity = mine ? Gravity.END : Gravity.START;
                params.setMargins(mine ? dp(28) : 0, dp(4), mine ? 0 : dp(28), dp(4));
                rows.addView(card, params);
                text(card, label, 13).setTextColor(0xFF355170);
                text(card, body, 17).setTextColor(0xFF172331);
                if (mine) card.setOnClickListener(v -> editDialog(id, body));
            }
        }
        if (peer != 0 && follow) {
            ScrollView target = scroll;
            target.post(() -> target.scrollTo(0, target.getChildAt(0).getHeight()));
        }
    }

    private void editDialog(int id, String body) {
        EditText input = new EditText(this);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(1000)});
        input.setText(body);
        input.setSelection(input.length());
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Моё сообщение").setView(input)
                .setPositiveButton("Сохранить", null)
                .setNegativeButton("Отмена", null)
                .setNeutralButton("Удалить", (d, w) -> new AlertDialog.Builder(this)
                        .setMessage("Удалить у обоих?")
                        .setPositiveButton("Удалить", (a, b) -> change("delete", id, ""))
                        .setNegativeButton("Отмена", null).show()).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String value = input.getText().toString().trim();
            if (value.isEmpty()) { input.setError("Введи текст"); return; }
            if (!value.equals(body)) change("edit", id, value);
            dialog.dismiss();
        });
    }

    private void change(String action, int id, String body) {
        if (!message.isEnabled()) return;
        if ("send".equals(action) && body.trim().isEmpty()) {
            message.setError("Введи текст");
            return;
        }
        int user = me, other = peer;
        EditText input = message;
        input.setEnabled(false);
        worker.execute(() -> {
            try {
                db.change(user, other, action, id, body);
                runOnUiThread(() -> {
                    input.setEnabled(true);
                    if (action.equals("send")) input.setText("");
                    if (!isDestroyed()) refresh();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    input.setEnabled(true);
                    note(e instanceof IllegalArgumentException ? e.getMessage() : "Не удалось записать сообщение");
                });
            }
        });
    }

    private void toggleSharing() {
        if (server != null) {
            stopSharing();
        } else {
            try {
                String ip = PhoneServer.wifiIp(this);
                server = new PhoneServer(this, db, ip);
                server.start();
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            } catch (Exception e) {
                stopSharing();
                note("Проверь подключение к Wi-Fi и разрешение локальной сети");
            }
        }
        showScreen(0, "");
    }

    private void stopSharing() {
        if (server != null) server.stop();
        server = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            refresh();
            timer.postDelayed(this, 1500);
        }
    };

    @Override public void onBackPressed() {
        if (peer != 0) showScreen(0, "");
        else super.onBackPressed();
    }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        timer.post(tick);
    }

    @Override protected void onStop() {
        visible = false;
        timer.removeCallbacks(tick);
        if (server != null) {
            stopSharing();
            showScreen(0, "");
        }
        super.onStop();
    }

    @Override protected void onDestroy() {
        stopSharing();
        worker.execute(db::close);
        worker.shutdown();
        super.onDestroy();
    }
}
