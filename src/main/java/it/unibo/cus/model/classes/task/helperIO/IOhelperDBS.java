package it.unibo.cus.model.classes.task.helperIO;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import it.unibo.cus.model.api.HelperInputOutput;
import it.unibo.cus.model.classes.State;
import it.unibo.cus.model.classes.task.helperConnections.CheckAndReconnectDBS;
import it.unibo.cus.model.enums.WorkMode;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Timer;
import java.util.TimerTask;

public class IOhelperDBS implements HelperInputOutput {

    private static HttpServer server;
    private static final long DBS_INACTIVE_TIMEOUT_MS = 10_000L;
    private static final Object LOCK = new Object();
    private static final Timer INACTIVITY_TIMER = new Timer("DBS-Inactivity-Timer", true);
    private static TimerTask inactivityTask;

    // Traccia se le singole richieste dell'handshake corrente hanno già ricevuto risposta
    private static boolean stateAnswered = false;
    private static boolean valveAnswered = false;
    private static boolean lastConfirmState = false;

    public IOhelperDBS() {
        try {
            resetInactivityTimer();
            server = HttpServer.create(new InetSocketAddress(8080), 0);
            server.createContext("/api/status", new StatusHandler());
            server.createContext("/api/command", new CommandHandler());
            server.setExecutor(null);
            server.start();
            System.out.println("HTTP Server for DBS started on port 8080");
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public static void resetInactivityTimer() {
        synchronized (LOCK) {
            State.dbsInactive = false;
            if (inactivityTask != null) {
                inactivityTask.cancel();
            }
            inactivityTask = new TimerTask() {
                @Override
                public void run() {
                    synchronized (LOCK) {
                        State.dbsInactive = true;
                    }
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

    static class StatusHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            CheckAndReconnectDBS.ping();
            resetInactivityTimer();

            boolean needStateConfirm;
            boolean needValveConfirm;

            synchronized (LOCK) {
                // Se sendConfirmHtml è appena diventato true, azzera i tracker delle risposte precedenti
                if (State.sendConfirmHtml && !lastConfirmState) {
                    stateAnswered = false;
                    valveAnswered = false;
                    State.htmlAnswerState = false;
                    State.htmlAnswerValve = false;
                }
                lastConfirmState = State.sendConfirmHtml;

                needStateConfirm = State.sendConfirmHtml
                        && (State.workMode != State.workModeWCS)
                        && !stateAnswered;

                needValveConfirm = State.sendConfirmHtml
                        && (State.valveOpenPercentage != State.valveOpenPercentageWCS)
                        && !valveAnswered;

                // Se sendConfirmHtml era true ma non c'è più nulla da confermare, sblocca WCS
                if (State.sendConfirmHtml && !needStateConfirm && !needValveConfirm) {
                    State.sendConfirmHtml = false;
                    lastConfirmState = false;
                }
            }

            String response = String.format(
                Locale.US,
                "{\"waterLevel\": %.2f, \"valveOpenPercentage\": %d, \"valveCurrentPercentage\": %d, \"workMode\": \"%s\", \"problemsState\": \"%s\", \"sendConfirmHtml\": %b, \"needStateConfirm\": %b, \"needValveConfirm\": %b, \"workModeWCS\": \"%s\", \"valveOpenPercentageWCS\": %d, \"dbsInactive\": %b}",
                State.waterLevel,
                State.valveOpenPercentage,
                State.valveCurrentPercentage,
                State.workMode.name(),
                State.problemsState.toString(),
                State.sendConfirmHtml,
                needStateConfirm,
                needValveConfirm,
                State.workModeWCS.name(),
                State.valveOpenPercentageWCS,
                State.dbsInactive
            );

            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
            exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
            exchange.sendResponseHeaders(200, bytes.length);

            try (OutputStream outputStream = exchange.getResponseBody()) {
                outputStream.write(bytes);
            }
        }
    }

    static class CommandHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            CheckAndReconnectDBS.ping();
            resetInactivityTimer();

            if ("POST".equals(exchange.getRequestMethod())) {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);

                synchronized (LOCK) {
                    // 1. Risposta handshake cambio modalità (STATE)
                    if (body.contains("hsMode=ACCEPT")) {
                        State.htmlAnswerState = true;
                        stateAnswered = true;
                        State.workMode = State.workModeWCS;
                    } else if (body.contains("hsMode=REJECT")) {
                        State.htmlAnswerState = false;
                        stateAnswered = true;
                    }

                    // 2. Risposta handshake cambio apertura valvola (VALVE)
                    if (body.contains("hsValve=ACCEPT")) {
                        State.htmlAnswerValve = true;
                        valveAnswered = true;
                        State.valveOpenPercentage = State.valveOpenPercentageWCS;
                    } else if (body.contains("hsValve=REJECT")) {
                        State.htmlAnswerValve = false;
                        valveAnswered = true;
                    }

                    // 3. Chiude sendConfirmHtml SOLO quando tutte le richieste pendenti sono state risposte
                    if (State.sendConfirmHtml) {
                        boolean stillWaitingState = (State.workMode != State.workModeWCS) && !stateAnswered;
                        boolean stillWaitingValve = (State.valveOpenPercentage != State.valveOpenPercentageWCS) && !valveAnswered;

                        if ((!stillWaitingState && !stillWaitingValve) || body.contains("hsEnd=true")) {
                            State.sendConfirmHtml = false;
                            lastConfirmState = false;
                        }
                    }

                    // 4. Comandi manuali diretti dalla dashboard (fuori dall'handshake WCS)
                    if (!body.contains("hsMode=") && !body.contains("hsValve=") && !body.contains("hsEnd=")) {
                        if (body.contains("workMode=MANUAL")) {
                            State.workMode = WorkMode.MANUAL;
                        } else if (body.contains("workMode=AUTOMATIC")) {
                            State.workMode = WorkMode.AUTOMATIC;
                        }

                        if (body.contains("valve=")) {
                            try {
                                String valStr = body.split("valve=")[1].split("&")[0];
                                State.valveOpenPercentage = Integer.parseInt(valStr.trim());
                            } catch (Exception ignored) {
                            }
                        }
                    }
                }

                byte[] respBytes = "OK".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
                exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
                exchange.sendResponseHeaders(200, respBytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(respBytes);
                }
            }
        }
    }
}