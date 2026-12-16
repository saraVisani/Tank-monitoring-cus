package it.unibo.cus.model.classes.task.helperIO;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import it.unibo.cus.model.api.HelperInputOutput;
import it.unibo.cus.model.classes.State;
import it.unibo.cus.model.enums.ProblemsState;
import it.unibo.cus.model.enums.WorkMode;
import it.unibo.cus.service.SerialChannel;
import jssc.SerialPortException;

public class IOhelperWCS implements HelperInputOutput{

    private static final String PORT = "COM7";

    private enum HandshakeState {
        /** No pending handshake. */
        IDLE,
        /** Waiting for confirmation of a work mode change. */
        STATE,
        /** Waiting for confirmation of a valve opening change. */
        VALVE,
        /** Waiting for confirmation of both work mode and valve changes. */
        ALL;
    }

    /** Current handshake state, tracking all pending WCS requests. */
    private HandshakeState handshake = HandshakeState.IDLE;
    private SerialChannel serial;
    /** This three variables store the last sent handshake message and the last sent states for comparison. So messages are not sent twice. */
    private String lastHandshakeMessage = "";
    private WorkMode lastStateSend;
    private int lastValveSend;

    public IOhelperWCS(){
        try {
            serial = new SerialChannel(PORT, 9600);
        } catch (Exception e) {
            serial = null;
        }
    }

    @Override
    public void read() {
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
        State.Snapshot snapshot = State.getSnapshot();
        boolean afterHandshake = false;
        // In automatic mode, valve confirmation is no longer required.
        if(this.isWaitingValve() && snapshot.workMode() == WorkMode.AUTOMATIC && snapshot.workModeWCS() == WorkMode.AUTOMATIC
            && !(snapshot.problemsState() == ProblemsState.UNCONNECTED && snapshot.problemsState() == ProblemsState.UNCON_NOT_AVAIL)){
            this.resolveHandshake(HandshakeState.VALVE);
            State.updateValveHandshake("VALVE", handshake.toString());
            if(!this.isWaiting()){
                afterHandshake = true;
            }
        }
        if(this.isWaiting()){
            if(!State.getSendConfirmHtml()){
                afterHandshake = true;
                // DBS has completed all pending confirmations.
                this.resolveHandshake(HandshakeState.ALL);
                State.endHandshake();
            } else {
                // Keep WCS informed about the pending handshake.
                String handMsg = switch (handshake) {
                    case STATE -> "Handshake-State";
                    case VALVE -> "Handshake-Valve";
                    case ALL -> "Handshake-All";
                    case IDLE -> "";
                };
                if(handMsg.equals(lastHandshakeMessage)){
                    return;
                }
                lastHandshakeMessage = handMsg;
                try {
                    serial.send(handMsg);
                } catch (SerialPortException e) {
                    e.printStackTrace();
                }
                return;
            }
        }
        // Send the regular system status once no handshake is pending.
        String message;
        State.WCSio wcsio = State.getWCSio();
        if(wcsio.workMode() != lastStateSend || afterHandshake){
            message = wcsio.workMode().toString();
            lastStateSend = wcsio.workMode();
        } else {
            message = "NAN";
        }
        message += "-" + wcsio.problemsState().toStringForCommunication();

        // Water level is omitted when TMS is disconnected.
        if (wcsio.problemsState() != ProblemsState.UNCONNECTED
                && wcsio.problemsState() != ProblemsState.UNCON_NOT_AVAIL) {
            message += "-" + wcsio.waterLevel();
        }

        // Include the valve target only when it is available in the current state.
        if (wcsio.problemsState() != ProblemsState.UNCON_NOT_AVAIL
                && (wcsio.workMode() == WorkMode.AUTOMATIC
                || wcsio.problemsState() != ProblemsState.NOT_AVAILABLE)
                && (wcsio.valveOpenPercentage() != lastValveSend || afterHandshake)) {
            message += "-" + wcsio.valveOpenPercentage();
            lastValveSend = wcsio.valveOpenPercentage();
        }
        try {
            serial.send(message);
        } catch (SerialPortException e) {
            System.err.println("Problem with serial line");
        }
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

    private boolean isWaiting(){
        return handshake != HandshakeState.IDLE;
    }

    private boolean isWaitingValve(){
        return handshake == HandshakeState.VALVE || handshake == HandshakeState.ALL;
    }

    /**
     * Resolves the specified pending request.
     * If both requests are pending, only the resolved request is removed.
     *
     * @param newState type of request to resolve
     */
    private void resolveHandshake(HandshakeState newState){
        switch (newState) {
                case VALVE:
                    switch (this.handshake) {
                        case VALVE:
                            this.handshake = HandshakeState.IDLE;
                            break;
                        case ALL:
                            this.handshake = HandshakeState.STATE;
                            break;
                        default:
                            break;
                    }
                    break;
                case STATE:
                    switch (this.handshake) {
                        case STATE:
                            this.handshake = HandshakeState.IDLE;
                            break;
                        case ALL:
                            this.handshake = HandshakeState.VALVE;
                            break;
                        default:
                            break;
                    }
                    break;
                case ALL:
                    this.handshake = HandshakeState.IDLE;
                default:
                    break;
            }
    }

    /**
     * Adds a pending request to the handshake.
     * If a different request is already pending, both are combined into ALL.
     *
     * @param newState type of request to add
     */
    private void addHandshake(HandshakeState newState){
        switch (newState) {
            case VALVE:
                switch (this.handshake) {
                    case STATE:
                        this.handshake = HandshakeState.ALL;
                        break;
                    case ALL:
                        break;
                    default:
                        this.handshake = newState;
                        break;
                }
                break;
            case STATE:
                switch (this.handshake) {
                    case VALVE:
                        this.handshake = HandshakeState.ALL;
                        break;
                    case ALL:
                        break;
                    default:
                        this.handshake = newState;
                        break;
                }
                break;
            default:
                break;
        }
    }

    /**
     * Splits a message using '-'.
     */
    @SuppressWarnings("null")
    private List<String> splitByDash(String part) {

        if (part == null || part.isBlank()) {
            return new ArrayList<>();
        }

        return Arrays.stream(part.split("-"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(java.util.stream.Collectors.toList());
    }

    /**
     * Parses a message received from WCS.
     *
     *<p><b>Message formats:</b>
     * <ul>
     *   <li><p><b>Manual mode:</b>
     *      <ul>
     *          <li>WorkMode-valvePositionCurrently-valveFinalPosition</li>
     *      </ul></li>
     *   <li><p><b>Automatic mode:</b>
     *          <ul>
     *          <li>WorkMode-valvePositionCurrently</li>
     *      </ul></li>
     *   <li><p><b>Handshake:</b>
     *          <ul>
     *          <li>WorkMode-valvePositionCurrently-valveFinalPosition</li>
     *      </ul></li>
     * </ul>
     * The final valve position and WorkMode is optional in handshake messages.
     *
     * @param msg message received from WCS
     */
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
            // Format: WorkMode-currentPosition
            // Format: WorkMode-currentPosition-finalPosition
            if(State.setWorkMode(receivedMode, true)){
                this.addHandshake(HandshakeState.STATE);
            }

            if (parts.size() >= 2) {
                State.setCurrentValvePercentage(parseInteger(parts.get(1)));
            }

            if (parts.size() >= 3) {
                if(State.setValveOpenPercentage(parseInteger(parts.get(2)), true)){
                    this.addHandshake(HandshakeState.STATE);
                }
            }

        } else {
            // Format: currentPosition
            // Format: currentPosition-finalPosition
            State.setCurrentValvePercentage(parseInteger(parts.get(0)));

            if (parts.size() >= 2) {
                if(State.setValveOpenPercentage(parseInteger(parts.get(1)), true)){
                    this.addHandshake(HandshakeState.STATE);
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
