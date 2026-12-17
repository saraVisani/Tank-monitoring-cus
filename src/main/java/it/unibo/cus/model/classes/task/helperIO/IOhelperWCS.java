package it.unibo.cus.model.classes.task.helperIO;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import it.unibo.cus.model.api.HelperInputOutput;
import it.unibo.cus.model.classes.State;
import it.unibo.cus.model.enums.HandshakePhase;
import it.unibo.cus.model.enums.HandshakeScope;
import it.unibo.cus.model.enums.ProblemsState;
import it.unibo.cus.model.enums.WorkMode;
import it.unibo.cus.service.SerialChannel;
import jssc.SerialPortException;

public class IOhelperWCS implements HelperInputOutput {

    private static final String PORT = "COM7";

    private SerialChannel serial;
    private String lastHandshakeMessage = "";
    private WorkMode lastStateSend;
    private int lastValveSend;

    public IOhelperWCS() {
        try {
            serial = new SerialChannel(PORT, 9600);
        } catch (Exception e) {
            serial = null;
        }
    }

    @Override
    public void read() {
        if (serial == null) {
            return;
        }
        try {
            serial.update();
        } catch (Exception e) {
            e.printStackTrace();
            return;
        }
        if (serial.hasMsg()) {
            String msg = serial.readMsg();
            if (msg == null || msg.isBlank()) {
                return;
            }
            parseMessage(msg);
        }
    }

    @Override
    public void send() {
        if (serial == null) {
            return;
        }

        State.WCSio wcsio = State.getWCSio();
        boolean afterHandshake = false;

        // In automatic mode (with active connection), valve confirmation is no longer required.
        boolean hasValidConnection = wcsio.problemsState() != ProblemsState.UNCONNECTED
                && wcsio.problemsState() != ProblemsState.UNCON_NOT_AVAIL;
        if (wcsio.scope().includesValve()
                && wcsio.workMode() == WorkMode.AUTOMATIC
                && wcsio.workModeWCS() == WorkMode.AUTOMATIC
                && hasValidConnection) {
            State.updateValveHandshake("VALVE", wcsio.scope().name());
            wcsio = State.getWCSio();
            if (wcsio.phase() == HandshakePhase.IDLE) {
                afterHandshake = true;
                lastHandshakeMessage = "";
            }
        }

        if (wcsio.phase() != HandshakePhase.IDLE) {
            if (wcsio.phase() == HandshakePhase.READY_FOR_WCS || !wcsio.sendConfirmHtml()) {
                State.endHandshake();
                lastHandshakeMessage = "";
                afterHandshake = true;
                wcsio = State.getWCSio();
            } else {
                String handMsg = toHandshakeMessage(wcsio.scope());
                if (handMsg.isEmpty() || handMsg.equals(lastHandshakeMessage)) {
                    return;
                }
                if (sendSerialSafe(handMsg, true)) {
                    lastHandshakeMessage = handMsg;
                }
                return;
            }
        }

        // Send the regular system status once no handshake is pending.
        String message;
        boolean stateChanged = wcsio.workMode() != lastStateSend || afterHandshake;
        if (stateChanged) {
            message = wcsio.workMode().toString();
        } else {
            message = "NAN";
        }
        message += "-" + wcsio.problemsState().toStringForCommunication();

        // Water level is omitted when TMS is disconnected.
        if (hasValidConnection) {
            message += "-" + wcsio.waterLevel();
        }

        // Include the valve target only when it is available in the current state.
        boolean valveChanged = wcsio.valveOpenPercentage() != lastValveSend || afterHandshake;
        boolean includeValve = wcsio.problemsState() != ProblemsState.UNCON_NOT_AVAIL
                && (wcsio.workMode() == WorkMode.AUTOMATIC
                || wcsio.problemsState() != ProblemsState.NOT_AVAILABLE)
                && valveChanged;

        if (includeValve) {
            message += "-" + wcsio.valveOpenPercentage();
        }

        if (sendSerialSafe(message, false)) {
            if (stateChanged) {
                lastStateSend = wcsio.workMode();
            }
            if (includeValve) {
                lastValveSend = wcsio.valveOpenPercentage();
            }
        }
    }

    private boolean sendSerialSafe(String payload, boolean handshakeMsg) {
        try {
            serial.send(payload);
            return true;
        } catch (SerialPortException e) {
            if (handshakeMsg) {
                e.printStackTrace();
            } else {
                System.err.println("Problem with serial line");
            }
            return false;
        }
    }

    private String toHandshakeMessage(HandshakeScope scope) {
        return switch (scope) {
            case STATE -> "Handshake-State";
            case VALVE -> "Handshake-Valve";
            case BOTH -> "Handshake-All";
            case NONE -> "";
        };
    }

    @Override
    public boolean guard() {
        boolean ok = serial != null && serial.isOpen();
        if (!ok) {
            try {
                serial = new SerialChannel(PORT, 9600);
            } catch (Exception e) {
                serial = null;
            }
            ok = serial != null && serial.isOpen();
        }
        return ok;
    }

    private List<String> splitByDash(String part) {
        if (part == null || part.isBlank()) {
            return new ArrayList<>();
        }
        return Arrays.stream(part.split("-"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    private void parseMessage(String msg) {
        if (msg == null || msg.isBlank()) {
            return;
        }

        List<String> parts = splitByDash(msg.trim());
        if (parts.isEmpty()) {
            return;
        }

        WorkMode receivedMode = WorkMode.toEnum(parts.get(0));

        if (receivedMode != null) {
            // Format: WorkMode-currentPosition or WorkMode-currentPosition-finalPosition
            State.updateWorkModes(receivedMode, true);

            if (parts.size() >= 2) {
                int currentPos = parseInteger(parts.get(1));
                if (currentPos >= 0 && currentPos <= 100) {
                    State.setCurrentValvePercentage(currentPos);
                }
            }

            if (parts.size() >= 3) {
                int targetPos = parseInteger(parts.get(2));
                if (targetPos >= 0 && targetPos <= 100) {
                    State.setValveOpenPercentage(targetPos, true);
                }
            }
        } else {
            // Format: currentPosition or currentPosition-finalPosition
            int currentPos = parseInteger(parts.get(0));
            if (currentPos >= 0 && currentPos <= 100) {
                State.setCurrentValvePercentage(currentPos);
            }

            if (parts.size() >= 2) {
                int targetPos = parseInteger(parts.get(1));
                if (targetPos >= 0 && targetPos <= 100) {
                    State.setValveOpenPercentage(targetPos, true);
                }
            }
        }
    }

    private int parseInteger(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}