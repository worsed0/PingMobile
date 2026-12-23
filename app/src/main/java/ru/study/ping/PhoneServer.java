package ru.study.ping;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import org.json.JSONObject;
import java.io.InputStream;
import java.net.Inet4Address;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import fi.iki.elonen.NanoHTTPD;

// Необязательный доступ с другого телефона по домашней сети Wi-Fi.
public class PhoneServer extends NanoHTTPD {
    private final ChatDb db;
    private final String address;
    private final String path = "/" + (10000000 + new SecureRandom().nextInt(90000000));
    private final Map<String, Integer> sessions = new ConcurrentHashMap<>();
    private final Context context;

    public PhoneServer(Context context, ChatDb db, String address) {
        super(address, 0);
        this.context = context.getApplicationContext();
        this.db = db;
        this.address = address;
    }

    public static String wifiIp(Context context) {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        Network network = manager.getActiveNetwork();
        NetworkCapabilities caps = manager.getNetworkCapabilities(network);
        LinkProperties links = manager.getLinkProperties(network);
        if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && links != null) {
            for (LinkAddress link : links.getLinkAddresses()) {
                if (link.getAddress() instanceof Inet4Address && link.getAddress().isSiteLocalAddress())
                    return link.getAddress().getHostAddress();
            }
        }
        throw new IllegalArgumentException("Подключи Android к домашней Wi-Fi сети");
    }

    public String url() {
        return "http://" + address + ":" + getListeningPort() + path;
    }

    private Response json(JSONObject result) {
        Response reply = newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", result.toString());
        reply.addHeader("Cache-Control", "no-store");
        return reply;
    }

    @Override public Response serve(IHTTPSession request) {
        String host = address + ":" + getListeningPort();
        String uri = request.getUri();
        if (!host.equals(request.getHeaders().get("host")) || !(uri.equals(path) || uri.equals(path + "/")))
            return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "404");
        if (request.getMethod() == Method.GET) {
            try {
                InputStream html = context.getAssets().open("phone.html");
                Response page = newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", html, html.available());
                page.addHeader("Referrer-Policy", "same-origin");
                page.addHeader("Cache-Control", "no-store");
                page.addHeader("X-Frame-Options", "DENY");
                return page;
            } catch (Exception e) {
                return newFixedLengthResponse("Нет файла phone.html");
            }
        }
        try {
            Map<String, String> headers = request.getHeaders();
            int length = Integer.parseInt(headers.get("content-length"));
            if (request.getMethod() != Method.POST || length < 1 || length > 16384 ||
                    !("http://" + host).equals(headers.get("origin")) ||
                    !"application/json".equalsIgnoreCase(headers.getOrDefault("content-type", "").split(";", 2)[0].trim()))
                return newFixedLengthResponse(Response.Status.FORBIDDEN, "text/plain", "403");
            Map<String, String> fields = new HashMap<>();
            request.parseBody(fields);
            JSONObject input = new JSONObject(fields.get("postData"));
            String action = input.getString("action");
            String token = input.optString("token");
            if (action.equals("login") || action.equals("register")) {
                int id = db.auth(input.getString("name"), input.getString("password"), action.equals("register"));
                token = UUID.randomUUID().toString();
                sessions.put(token, id);
                return json(new JSONObject().put("token", token));
            }
            Integer me = sessions.get(token);
            if (me == null) return json(new JSONObject().put("expired", true));
            if (action.equals("logout")) {
                sessions.remove(token);
                return json(new JSONObject());
            }
            int peer = input.optInt("peer");
            if (!action.equals("read"))
                db.change(me, peer, action, input.optInt("id"), input.optString("body"));
            return json(new JSONObject().put("users", db.users(me)).put("messages", db.messages(me, peer)));
        } catch (IllegalArgumentException ex) {
            Map<String, String> error = new HashMap<>();
            error.put("error", ex.getMessage());
            return json(new JSONObject(error));
        } catch (Exception ex) {
            return json(new JSONObject(java.util.Collections.singletonMap("error", "Проверь данные и собеседника")));
        }
    }
}
