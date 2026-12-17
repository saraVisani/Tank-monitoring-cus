package it.unibo.cus.model.classes.task.helperIO;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import it.unibo.cus.model.api.HelperInputOutput;
import it.unibo.cus.model.classes.State;
import it.unibo.cus.model.classes.task.helperConnections.CheckAndReconnectDBS;
import it.unibo.cus.model.enums.HandshakePhase;
import it.unibo.cus.model.enums.HandshakeScope;
import it.unibo.cus.model.enums.WorkMode;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Timer;
import java.util.TimerTask;

public class IOhelperDBS implements HelperInputOutput {

    private static final int SERVER_PORT = 8080;
    private static final long DBS_INACTIVE_TIMEOUT_MS = 10_000L;
    private static final Timer INACTIVITY_TIMER = new Timer("DBS-Inactivity-Timer", true);

    private static HttpServer server;
    private static TimerTask inactivityTask;

    public IOhelperDBS() {
        startServerIfNeeded();
        resetInactivityTimer();
    }

    private static synchronized void startServerIfNeeded() {
        if (server != null) {
            return;
        }
        try {
            HttpServer created = HttpServer.create(new InetSocketAddress(SERVER_PORT), 0);
            created.createContext("/api/status", new StatusHandler());
            created.createContext("/api/command", new CommandHandler());
            created.setExecutor(null);
            created.start();
            server = created;
            System.out.println("HTTP Server for DBS started on port " + SERVER_PORT);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public static void resetInactivityTimer() {
        synchronized (INACTIVITY_TIMER) {
            State.setDbsInactive(false);
            if (inactivityTask != null) {
                inactivityTask.cancel();
            }
            inactivityTask = new TimerTask() {
                @Override
                public void run() {
                    State.setDbsInactive(true);
                }
            };
            INACTIVITY_TIMER.schedule(inactivityTask, DBS_INACTIVE_TIMEOUT_MS);
        }
    }

    @Override
    public void read() {
    }

    @Override
    public void send() {
    }

    @Override
    public boolean guard() {
        return true;
    }

    private static void addCorsHeaders(Headers headers) {
        headers.set("Content-Type", "application/json; charset=UTF-8");
        headers.set("Access-Control-Allow-Origin", "*");
        headers.set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        headers.set("Access-Control-Allow-Headers", "Content-Type");
    }

    private static void sendResponse(HttpExchange exchange, int statusCode, String contentType, String body)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    static class StatusHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                addCorsHeaders(exchange.getResponseHeaders());
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain; charset=UTF-8", "Method Not Allowed");
                return;
            }

            CheckAndReconnectDBS.ping();
            resetInactivityTimer();

            State.Snapshot snapshot = State.getSnapshot();
            HandshakePhase phase = snapshot.phase() != null ? snapshot.phase() : HandshakePhase.IDLE;
            HandshakeScope scope = snapshot.scope() != null ? snapshot.scope() : HandshakeScope.NONE;

            boolean includesState = scope == HandshakeScope.STATE || scope == HandshakeScope.BOTH;
            boolean includesValve = scope == HandshakeScope.VALVE || scope == HandshakeScope.BOTH;

            boolean needStateConfirm = snapshot.sendConfirmHtml()
                    && phase == HandshakePhase.AWAITING_USER
                    && includesState
                    && snapshot.htmlAnswerState() == null;

            boolean needValveConfirm = snapshot.sendConfirmHtml()
                    && phase == HandshakePhase.AWAITING_USER
                    && includesValve
                    && snapshot.htmlAnswerValve() == null;

            if (snapshot.sendConfirmHtml() && !needStateConfirm && !needValveConfirm && phase == HandshakePhase.IDLE) {
                State.setSendConfirmHtml(false);
                snapshot = State.getSnapshot();
            }

            String response = String.format(
                Locale.US,
                "{\"waterLevel\": %.2f, \"valveOpenPercentage\": %d, \"valveCurrentPercentage\": %d, \"workMode\": \"%s\", \"problemsState\": \"%s\", \"sendConfirmHtml\": %b, \"needStateConfirm\": %b, \"needValveConfirm\": %b, \"workModeWCS\": \"%s\", \"valveOpenPercentageWCS\": %d, \"dbsInactive\": %b}",
                snapshot.waterLevel(),
                snapshot.valveOpenPercentage(),
                snapshot.valveCurrentPercentage(),
                snapshot.workMode().name(),
                snapshot.problemsState().toString(),
                snapshot.sendConfirmHtml(),
                needStateConfirm,
                needValveConfirm,
                snapshot.workModeWCS().name(),
                snapshot.valveOpenPercentageWCS(),
                snapshot.dbsInactive()
            );

            sendResponse(exchange, 200, "application/json; charset=UTF-8", response);
        }
    }

    static class CommandHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                addCorsHeaders(exchange.getResponseHeaders());
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain; charset=UTF-8", "Method Not Allowed");
                return;
            }

            CheckAndReconnectDBS.ping();
            resetInactivityTimer();

            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);

            // 1. Risposta handshake cambio modalità (STATE)
            if (body.contains("hsMode=ACCEPT")) {
                State.setHtmlAnswerState(true);
            } else if (body.contains("hsMode=REJECT")) {
                State.setHtmlAnswerState(false);
            }

            // 2. Risposta handshake cambio apertura valvola (VALVE)
            if (body.contains("hsValve=ACCEPT")) {
                State.setHtmlAnswerValve(true);
            } else if (body.contains("hsValve=REJECT")) {
                State.setHtmlAnswerValve(false);
            }

            // 3. Chiusura esplicita handshake dalla dashboard
            if (body.contains("hsEnd=true")) {
                State.setSendConfirmHtml(false);
            }

            // 4. Comandi manuali diretti dalla dashboard (fuori dall'handshake WCS)
            if (!body.contains("hsMode=") && !body.contains("hsValve=") && !body.contains("hsEnd=")) {
                if (body.contains("workMode=MANUAL")) {
                    State.setWorkMode(WorkMode.MANUAL);
                } else if (body.contains("workMode=AUTOMATIC")) {
                    State.setWorkMode(WorkMode.AUTOMATIC);
                }

                if (body.contains("valve=")) {
                    try {
                        String valStr = body.split("valve=")[1].split("&")[0];
                        int val = Integer.parseInt(valStr.trim());
                        if (val >= 0 && val <= 100) {
                            State.setValveOpenPercentage(val);
                        }
                    } catch (Exception ignored) {
                    }
                }
            }

            sendResponse(exchange, 200, "text/plain; charset=UTF-8", "OK");
        }
    }
}