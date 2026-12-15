/*
 * Copyright 2026 Morphe.
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */
package app.morphe.extension.music.patches.jam;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.widget.Toast;

import app.morphe.extension.music.settings.Settings;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.json.JSONObject;

/**
 * Explicitly enabled, phone-hosted HTTP transport for the existing Jam native queue bridge.
 *
 * <p>The server binds only to a private IPv4 address on a Wi-Fi-like interface. It owns no
 * foreground service, wake lock, polling loop, or persistent token. Each HTTP connection carries
 * one bounded request and is then closed.
 */
public final class RemoteControlServer {
    private static final String LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK";
    private static final int REQUEST_LOCAL_NETWORK = 0x4d52;
    private static final int MAX_HEADER_BYTES = 8192;
    private static final int MAX_BODY_BYTES = 32768;
    private static final long PAIRING_WINDOW_MS = TimeUnit.MINUTES.toMillis(10);
    private static final long ATTEMPT_WINDOW_MS = TimeUnit.MINUTES.toMillis(1);
    private static final int MAX_PAIR_ATTEMPTS = 5;
    private static final String CSP =
            "default-src 'self'; img-src 'self' data:; style-src 'self'; script-src 'self'; "
            + "connect-src 'self'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'";

    private static RemoteControlServer instance;
    private static String lastError = "Remote control is not running";

    private final Context application;
    private final InetAddress address;
    private final ServerSocket listener;
    private final ThreadPoolExecutor clients;
    private final Map<String, AttemptWindow> failedAttempts = new HashMap<>();
    private volatile boolean running;
    private volatile String pairingCode = RemoteControlProtocol.newPairingCode();
    private volatile long pairingExpiresAt = System.currentTimeMillis() + PAIRING_WINDOW_MS;
    private volatile String accessToken;

    private RemoteControlServer(Context context, InetAddress bindAddress) throws IOException {
        application = context.getApplicationContext();
        address = bindAddress;
        listener = new ServerSocket();
        listener.setReuseAddress(true);
        listener.bind(new InetSocketAddress(address, 0), 8);
        listener.setSoTimeout(10000);
        clients = new ThreadPoolExecutor(
                1, 4, 30, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(16),
                runnable -> {
                    Thread thread = new Thread(runnable, "Morphe-Music-Remote-HTTP");
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy()
        );
    }

    /** Starts or stops the listener based on the user-facing setting. */
    public static synchronized void sync(Context context) {
        if (context == null) return;
        if (!Settings.REMOTE_CONTROL_ENABLED.get()) {
            stopLocked();
            lastError = "Remote control is disabled in YouTube Music settings";
            return;
        }
        if (instance != null && instance.running) return;
        stopLocked();
        if (!hasLocalNetworkPermission(context)) {
            lastError = "Grant Local network access, then open Connect to computer again";
            return;
        }
        try {
            InetAddress address = findWifiAddress();
            RemoteControlServer server = new RemoteControlServer(context, address);
            instance = server;
            server.start();
            lastError = "";
        } catch (Exception error) {
            instance = null;
            lastError = error.getMessage() == null
                    ? "Could not start the local remote server"
                    : error.getMessage();
        }
    }

    /** Displays the one-time code and local URL. The user must initiate this from settings. */
    public static void showConnectionInfo(Context context) {
        if (context == null) return;
        if (!Settings.REMOTE_CONTROL_ENABLED.get()) {
            sync(context);
            showMessage(context, "Enable Music Remote control in YouTube Music settings first");
            return;
        }
        if (!hasLocalNetworkPermission(context)) {
            Activity activity = JamUI.activity(context);
            if (activity != null && Build.VERSION.SDK_INT >= 37
                    && activity.getApplicationInfo().targetSdkVersion >= 37) {
                activity.requestPermissions(
                        new String[] {LOCAL_NETWORK_PERMISSION},
                        REQUEST_LOCAL_NETWORK
                );
                showMessage(context, "Allow Local network access, then tap Connect to computer again");
            } else {
                showMessage(context, "Local network permission is not available on this Android version");
            }
            return;
        }

        sync(context);
        RemoteControlServer server;
        synchronized (RemoteControlServer.class) {
            server = instance;
        }
        if (server == null || !server.running) {
            showMessage(context, lastError.isEmpty()
                    ? "Connect your phone to Wi-Fi and try again"
                    : lastError);
            return;
        }

        String code;
        boolean paired;
        synchronized (server) {
            if (server.accessToken == null && System.currentTimeMillis() > server.pairingExpiresAt) {
                server.pairingCode = RemoteControlProtocol.newPairingCode();
                server.pairingExpiresAt = System.currentTimeMillis() + PAIRING_WINDOW_MS;
            }
            paired = server.accessToken != null;
            code = paired ? "Already paired" : server.pairingCode;
        }
        String url = "http://" + server.address.getHostAddress() + ":" + server.listener.getLocalPort();
        String message = "On your Windows PC or Chromebook, open:\n\n"
                + url + "\n\n"
                + "One-time pairing code:\n" + code + "\n\n"
                + "Both devices must be on the same trusted Wi-Fi network. This local HTTP connection "
                + "is not encrypted; do not pair on public or untrusted Wi-Fi.";
        Activity activity = JamUI.activity(context);
        if (activity == null) {
            showMessage(context, message);
            return;
        }
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity)
                .setTitle("Connect to computer")
                .setMessage(message)
                .setPositiveButton("Copy URL and code", (window, which) -> {
                    ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(
                            Context.CLIPBOARD_SERVICE
                    );
                    if (clipboard != null) {
                        clipboard.setPrimaryClip(ClipData.newPlainText(
                                "Morphe Music Remote",
                                url + "\nPairing code: " + code
                        ));
                        Toast.makeText(activity, "Connection details copied", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Close", null);
        if (paired) {
            dialog.setNeutralButton("Revoke browser access", (window, which) -> {
                synchronized (server) {
                    server.accessToken = null;
                    server.pairingCode = RemoteControlProtocol.newPairingCode();
                    server.pairingExpiresAt = System.currentTimeMillis() + PAIRING_WINDOW_MS;
                }
                showConnectionInfo(activity);
            });
        }
        dialog.show();
    }

    private static boolean hasLocalNetworkPermission(Context context) {
        return Build.VERSION.SDK_INT < 37
                || context.getApplicationInfo().targetSdkVersion < 37
                || context.checkSelfPermission(LOCAL_NETWORK_PERMISSION) == PackageManager.PERMISSION_GRANTED;
    }

    private static void showMessage(Context context, String message) {
        Activity activity = JamUI.activity(context);
        if (activity != null) {
            new AlertDialog.Builder(activity)
                    .setTitle("Music Remote")
                    .setMessage(message)
                    .setPositiveButton("OK", null)
                    .show();
        } else {
            Toast.makeText(context.getApplicationContext(), message, Toast.LENGTH_LONG).show();
        }
    }

    private static synchronized void stopLocked() {
        RemoteControlServer old = instance;
        instance = null;
        if (old != null) old.stop();
    }

    private void start() {
        running = true;
        Thread acceptor = new Thread(this::acceptLoop, "Morphe-Music-Remote-Acceptor");
        acceptor.setDaemon(true);
        acceptor.start();
    }

    private void stop() {
        running = false;
        try {
            listener.close();
        } catch (IOException ignored) {
        }
        clients.shutdownNow();
        synchronized (this) {
            accessToken = null;
            pairingCode = null;
        }
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket socket = listener.accept();
                socket.setSoTimeout(30000);
                socket.setTcpNoDelay(true);
                try {
                    clients.execute(() -> handle(socket));
                } catch (RejectedExecutionException overloaded) {
                    closeQuietly(socket);
                }
            } catch (SocketTimeoutException retry) {
                // Check the opt-in switch occasionally without a busy polling loop.
                if (!Settings.REMOTE_CONTROL_ENABLED.get()) stop();
            } catch (IOException error) {
                if (running) lastError = "Remote listener stopped: " + error.getMessage();
                running = false;
            }
        }
    }

    private void handle(Socket socket) {
        try (Socket client = socket) {
            OutputStream output = client.getOutputStream();
            try {
                Request request = readRequest(client.getInputStream());
                if (request == null) return;

                String host = request.headers.get("host");
                String expectedHost = address.getHostAddress() + ":" + listener.getLocalPort();
                if (host == null || !expectedHost.equalsIgnoreCase(host)) {
                    respond(output, 421, "application/json; charset=utf-8", jsonError("Invalid Host header"));
                    return;
                }
                String origin = request.headers.get("origin");
                if (origin != null && !("http://" + expectedHost).equalsIgnoreCase(origin)) {
                    respond(output, 403, "application/json; charset=utf-8", jsonError("Cross-origin request rejected"));
                    return;
                }

                route(request, output, client.getInetAddress().getHostAddress());
            } catch (RequestException error) {
                respond(output, error.status, "application/json; charset=utf-8",
                        jsonError(error.getMessage()));
            } catch (Exception error) {
                // Keep the socket open while returning failures. Catching outside the
                // try-with-resources block attempts to write after the socket is closed.
                String detail = error.getMessage();
                String message = "Remote request failed"
                        + (detail == null || detail.isEmpty()
                        ? " (" + error.getClass().getSimpleName() + ")"
                        : ": " + detail);
                respond(output, 500, "application/json; charset=utf-8", jsonError(message));
            }
        } catch (IOException ignored) {
            // The peer disconnected before the response could be completed.
        }
    }

    private void route(Request request, OutputStream output, String remoteAddress) throws Exception {
        if (!Settings.REMOTE_CONTROL_ENABLED.get()) {
            stop();
            respond(output, 403, "application/json; charset=utf-8", jsonError("Music Remote is disabled"));
            return;
        }
        String method = request.method;
        String path = request.path;

        if ("GET".equals(method) && "/".equals(path)) {
            respond(output, 200, "text/html; charset=utf-8", asset("remote/index.html"));
            return;
        }
        if ("GET".equals(method) && "/app.css".equals(path)) {
            respond(output, 200, "text/css; charset=utf-8", asset("remote/app.css"));
            return;
        }
        if ("GET".equals(method) && "/app.js".equals(path)) {
            respond(output, 200, "application/javascript; charset=utf-8", asset("remote/app.js"));
            return;
        }

        if ("POST".equals(method) && "/api/pair".equals(path)) {
            pair(request, output, remoteAddress);
            return;
        }
        if ("GET".equals(method) && "/api/state".equals(path)) {
            if (!authorized(request)) {
                respond(output, 401, "application/json; charset=utf-8", jsonError("Pair this browser first"));
                return;
            }
            JSONObject state = JamBridgeService.remoteCall(new JSONObject().put("op", "SNAPSHOT"));
            respond(output, 200, "application/json; charset=utf-8", bytes(state.toString()));
            return;
        }
        if ("POST".equals(method) && "/api/command".equals(path)) {
            if (!authorized(request)) {
                respond(output, 401, "application/json; charset=utf-8", jsonError("Remote session expired; pair again"));
                return;
            }
            JSONObject command = new JSONObject(new String(request.body, StandardCharsets.UTF_8));
            if (!RemoteControlProtocol.isAllowedCommand(command.optString("op", null))) {
                respond(output, 400, "application/json; charset=utf-8", jsonError("Unsupported remote command"));
                return;
            }
            JSONObject result = JamBridgeService.remoteCall(command);
            respond(output, 200, "application/json; charset=utf-8", bytes(result.toString()));
            return;
        }
        if ("POST".equals(method) && "/api/unpair".equals(path)) {
            if (!authorized(request)) {
                respond(output, 401, "application/json; charset=utf-8", jsonError("Remote session expired"));
                return;
            }
            synchronized (this) {
                accessToken = null;
                pairingCode = RemoteControlProtocol.newPairingCode();
                pairingExpiresAt = System.currentTimeMillis() + PAIRING_WINDOW_MS;
            }
            respond(output, 200, "application/json; charset=utf-8", bytes("{\"ok\":true}"));
            return;
        }

        if (!"GET".equals(method) && !"POST".equals(method)) {
            respond(output, 405, "application/json; charset=utf-8", jsonError("Method not allowed"));
        } else {
            respond(output, 404, "application/json; charset=utf-8", jsonError("Not found"));
        }
    }

    private void pair(Request request, OutputStream output, String remoteAddress) throws Exception {
        JSONObject body;
        try {
            body = new JSONObject(new String(request.body, StandardCharsets.UTF_8));
        } catch (Exception malformed) {
            respond(output, 400, "application/json; charset=utf-8", jsonError("Invalid pairing request"));
            return;
        }
        String supplied = body.optString("code", "");
        long now = System.currentTimeMillis();
        synchronized (this) {
            pruneAttempts(now);
            AttemptWindow attempts = failedAttempts.get(remoteAddress);
            if (attempts != null && attempts.count >= MAX_PAIR_ATTEMPTS
                    && now - attempts.startedAt < ATTEMPT_WINDOW_MS) {
                respond(output, 429, "application/json; charset=utf-8", jsonError("Too many pairing attempts; try again in one minute"));
                return;
            }
            if (accessToken != null) {
                respond(output, 409, "application/json; charset=utf-8", jsonError("A browser is already paired; unpair it first"));
                return;
            }
            if (!RemoteControlProtocol.isPairingCode(supplied)
                    || pairingCode == null
                    || now > pairingExpiresAt
                    || !RemoteControlProtocol.equalSecret(pairingCode, supplied)) {
                recordFailure(remoteAddress, now);
                respond(output, 401, "application/json; charset=utf-8", jsonError("Pairing code is invalid or expired"));
                return;
            }
            accessToken = RemoteControlProtocol.newToken();
            pairingCode = null;
            failedAttempts.remove(remoteAddress);
            respond(output, 200, "application/json; charset=utf-8",
                    bytes(new JSONObject().put("ok", true).put("token", accessToken).toString()));
        }
    }

    private synchronized boolean authorized(Request request) {
        String header = request.headers.get("authorization");
        if (header == null || !header.startsWith("Bearer ")) return false;
        return RemoteControlProtocol.equalSecret(accessToken, header.substring(7));
    }

    private void recordFailure(String address, long now) {
        AttemptWindow value = failedAttempts.get(address);
        if (value == null || now - value.startedAt >= ATTEMPT_WINDOW_MS) {
            failedAttempts.put(address, new AttemptWindow(now, 1));
        } else {
            value.count++;
        }
        if (failedAttempts.size() > 128) pruneAttempts(now);
    }

    private void pruneAttempts(long now) {
        failedAttempts.entrySet().removeIf(entry ->
                now - entry.getValue().startedAt >= ATTEMPT_WINDOW_MS);
    }

    private byte[] asset(String name) throws IOException {
        try (InputStream input = application.getAssets().open(name);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
                if (output.size() > 512 * 1024) throw new IOException("Remote page asset is too large");
            }
            return output.toByteArray();
        }
    }

    private static Request readRequest(InputStream input) throws IOException {
        byte[] headerBytes = readHeader(input);
        if (headerBytes == null) return null;
        String header = new String(headerBytes, StandardCharsets.ISO_8859_1);
        String[] lines = header.split("\\r\\n");
        if (lines.length == 0) throw new RequestException(400, "Invalid HTTP request");
        String[] first = lines[0].split(" ");
        if (first.length != 3 || !first[2].startsWith("HTTP/1.")) {
            throw new RequestException(400, "Invalid HTTP request line");
        }
        if (!first[1].startsWith("/") || first[1].length() > 2048) {
            throw new RequestException(400, "Invalid request target");
        }
        Map<String, String> headers = new HashMap<>();
        for (int i = 1; i < lines.length; i++) {
            if (lines[i].isEmpty()) continue;
            int colon = lines[i].indexOf(':');
            if (colon <= 0) throw new RequestException(400, "Invalid HTTP header");
            String key = lines[i].substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = lines[i].substring(colon + 1).trim();
            if (headers.putIfAbsent(key, value) != null) {
                throw new RequestException(400, "Duplicate HTTP header");
            }
        }
        if (headers.containsKey("transfer-encoding")) {
            throw new RequestException(400, "Transfer encoding is not supported");
        }
        int length = 0;
        String lengthHeader = headers.get("content-length");
        if (lengthHeader != null) {
            try {
                length = Integer.parseInt(lengthHeader);
            } catch (NumberFormatException invalid) {
                throw new RequestException(400, "Invalid Content-Length");
            }
        }
        if (length < 0 || length > MAX_BODY_BYTES) {
            throw new RequestException(413, "Request body is too large");
        }
        byte[] body = readBody(input, length);
        String path = first[1].split("\\?", 2)[0];
        return new Request(first[0], path, headers, body);
    }

    private static byte[] readHeader(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        int matched = 0;
        while (output.size() < MAX_HEADER_BYTES) {
            int value = input.read();
            if (value < 0) {
                return output.size() == 0 ? null : throwBadHeader();
            }
            output.write(value);
            if ((matched == 0 || matched == 2) && value == '\r') matched++;
            else if ((matched == 1 || matched == 3) && value == '\n') matched++;
            else matched = value == '\r' ? 1 : 0;
            if (matched == 4) return output.toByteArray();
        }
        throw new RequestException(413, "HTTP headers are too large");
    }

    private static byte[] throwBadHeader() throws RequestException {
        throw new RequestException(400, "Incomplete HTTP headers");
    }

    private static byte[] readBody(InputStream input, int length) throws IOException {
        byte[] body = new byte[length];
        int offset = 0;
        while (offset < length) {
            int count = input.read(body, offset, length - offset);
            if (count < 0) throw new RequestException(400, "Incomplete request body");
            offset += count;
        }
        return body;
    }

    private static void respond(OutputStream output, int status, String type, byte[] body)
            throws IOException {
        String reason;
        switch (status) {
            case 200: reason = "OK"; break;
            case 400: reason = "Bad Request"; break;
            case 401: reason = "Unauthorized"; break;
            case 403: reason = "Forbidden"; break;
            case 404: reason = "Not Found"; break;
            case 405: reason = "Method Not Allowed"; break;
            case 409: reason = "Conflict"; break;
            case 413: reason = "Payload Too Large"; break;
            case 421: reason = "Misdirected Request"; break;
            case 429: reason = "Too Many Requests"; break;
            default: reason = "Internal Server Error"; break;
        }
        String headers = "HTTP/1.1 " + status + " " + reason + "\r\n"
                + "Content-Type: " + type + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Connection: close\r\n"
                + "Cache-Control: no-store\r\n"
                + "X-Content-Type-Options: nosniff\r\n"
                + "Content-Security-Policy: " + CSP + "\r\n\r\n";
        output.write(headers.getBytes(StandardCharsets.US_ASCII));
        output.write(body);
        output.flush();
    }

    private static byte[] jsonError(String message) {
        try {
            return new JSONObject().put("ok", false).put("error", message).toString()
                    .getBytes(StandardCharsets.UTF_8);
        } catch (Exception impossible) {
            return bytes("{\"ok\":false,\"error\":\"Request failed\"}");
        }
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static InetAddress findWifiAddress() throws SocketException {
        List<InetAddress> wifi = new ArrayList<>();
        List<InetAddress> privateAddresses = new ArrayList<>();
        Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
        if (interfaces == null) throw new SocketException("No network interfaces are available");
        for (NetworkInterface network : Collections.list(interfaces)) {
            try {
                if (!network.isUp() || network.isLoopback()) continue;
            } catch (SocketException ignored) {
                continue;
            }
            String name = network.getName().toLowerCase(Locale.ROOT);
            boolean wifiLike = name.startsWith("wlan") || name.startsWith("wifi")
                    || name.startsWith("ap") || name.startsWith("swlan");
            Enumeration<InetAddress> addresses = network.getInetAddresses();
            while (addresses.hasMoreElements()) {
                InetAddress address = addresses.nextElement();
                if (!(address instanceof Inet4Address) || !address.isSiteLocalAddress()
                        || address.isLoopbackAddress() || address.isLinkLocalAddress()) continue;
                privateAddresses.add(address);
                if (wifiLike) wifi.add(address);
            }
        }
        if (!wifi.isEmpty()) return wifi.get(0);
        if (!privateAddresses.isEmpty()) return privateAddresses.get(0);
        throw new SocketException("No private Wi-Fi IPv4 address found; connect the phone to Wi-Fi");
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }

    private static final class Request {
        final String method;
        final String path;
        final Map<String, String> headers;
        final byte[] body;

        Request(String method, String path, Map<String, String> headers, byte[] body) {
            this.method = method;
            this.path = path;
            this.headers = headers;
            this.body = body;
        }
    }

    private static final class AttemptWindow {
        final long startedAt;
        int count;

        AttemptWindow(long startedAt, int count) {
            this.startedAt = startedAt;
            this.count = count;
        }
    }

    private static final class RequestException extends IOException {
        final int status;

        RequestException(int status, String message) {
            super(message);
            this.status = status;
        }
    }
}
