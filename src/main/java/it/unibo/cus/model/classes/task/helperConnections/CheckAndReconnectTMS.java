package it.unibo.cus.model.classes.task.helperConnections;

import it.unibo.cus.service.MqttService;
import it.unibo.cus.model.api.HelperCheckConnection;
import it.unibo.cus.model.classes.State;
import it.unibo.cus.model.enums.ProblemsState;

public class CheckAndReconnectTMS implements HelperCheckConnection {

    private final MqttService mqttService;

    public CheckAndReconnectTMS() {
        this.mqttService = new MqttService();
        State.serviceMQTT = this.mqttService;

        try {
            this.mqttService.connect();
        } catch (org.eclipse.paho.client.mqttv3.MqttException e) {
            System.err.println(
                "Initial MQTT connection failed: " + e.getMessage()
            );
        }
    }

    @Override
    public boolean checkConnection() {
        return mqttService.isConnected() && mqttService.isTMSConnected();
    }

    @Override
    public boolean tryReconnect() {
        // The MQTT client manages reconnection automatically.
        return mqttService.isConnected() && mqttService.isTMSConnected();
    }

    @Override
    public String getTimerName() {
        return "TMS";
    }

    @Override
    public long getTimerPeriod() {
        return 300;
    }

    @Override
    public Runnable getTimeoutAction() {
        return () -> {
            switch (State.getProblemsState()) {
                case OK:
                    State.setProblemsState(ProblemsState.UNCONNECTED);
                    break;
                case NOT_AVAILABLE:
                    State.setProblemsState(ProblemsState.UNCON_NOT_AVAIL);
                    break;
                default:
                    break;
            }
        };
    }

}
