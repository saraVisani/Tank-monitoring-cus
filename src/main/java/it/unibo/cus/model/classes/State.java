package it.unibo.cus.model.classes;

import it.unibo.cus.model.classes.task.DecideOpening;
import it.unibo.cus.model.classes.task.helperIO.IOhelperDBS;
import it.unibo.cus.model.classes.task.helperIO.IOhelperWCS;
import it.unibo.cus.model.enums.ProblemsState;
import it.unibo.cus.model.enums.WorkMode;
import it.unibo.cus.service.MqttService;
import it.unibo.cus.model.enums.HandshakePhase;
import it.unibo.cus.model.enums.HandshakeScope;

/**
 * Stores the global state of the system.
 */
public final class State {

    private static final Object LOCK = new Object();

    private static HandshakePhase phase = HandshakePhase.IDLE;
    private static HandshakeScope scope = HandshakeScope.NONE;

    private static WorkMode workMode = WorkMode.AUTOMATIC;
    private static ProblemsState problemsState = ProblemsState.UNCON_NOT_AVAIL;

    /**
     * WCS workMode change.
     *
     * <p>Represents the mode changes called by WCS while waiting confirmation.
     *
     * <p><b>Modified by:</b>
     * <ul>
     *   <li>{@link IOhelperWCS}</li>
     * </ul>
     *
     * @see #htmlAnswerState
     * @see #sendConfirmHtml
     * @see #dbsInactive
     */
    private static WorkMode workModeWCS = WorkMode.AUTOMATIC;

    /**
     * Desired valve opening percentage.
     *
     * <p>Represents the target opening percentage requested by the control logic.
     * It indicates where the valve should be positioned, not its current physical
     * position.
     *
     * <p><b>Modified by:</b>
     * <ul>
     *   <li>{@link DecideOpening} in automatic mode.</li>
     *   <li>{@link IOhelperDBS} in manual mode.</li>
     *   <li>{@link IOhelperWCS} in manual mode, only after DBS confirmation.</li>
     * </ul>
     *
     * @see #valveCurrentPercentage
     * @see #valveOpenPercentageWCS
     */
    private static int valveOpenPercentage = 0;

    /**
     * Current valve opening percentage.
     *
     * <p>Represents the valve's current physical opening, as reported by WCS.
     * Unlike {@link #valveOpenPercentage}, this variable describes the current
     * position rather than the desired position.
     *
     * <p><b>Modified by:</b>
     * <ul>
     *   <li>{@link IOhelperWCS}.</li>
     * </ul>
     *
     * @see #valveOpenPercentage
     */
    private static int valveCurrentPercentage = 0;

    /**
     * WCS potentiometer opening percentage.
     *
     * <p>Represents the opening percentage requested through the WCS
     * potentiometer while the system is in manual mode.
     *
     * <p><b>Modified by:</b>
     * <ul>
     *   <li>{@link IOhelperWCS} in manual mode.</li>
     * </ul>
     *
     * @see #valveOpenPercentage
     * @see #valveCurrentPercentage
     */
    private static int valveOpenPercentageWCS = 0;

    /**
     * Indicates whether DBS has been inactive for too long.
     *
     * <p>When {@code true}, confirmation requests from WCS are
     * automatically accepted without waiting for the HTML interface.
     *
     * <p>Modified by {@code IOhelperDBS}.
     *
     * @see #htmlAnswerState
     * @see #sendConfirmHtml
     * @see #htmlAnswerValve
     */
    private static boolean dbsInactive = false;

    /**
     * HTML confirmation handshake flag.
     */
    private static boolean sendConfirmHtml = false;

    /**
     * HTML confirmation result for valve opening change:
     * {@code null} = not answered yet, {@code true} = accepted, {@code false} = rejected.
     */
    private static Boolean htmlAnswerValve = null;

    /**
     * HTML confirmation result for work state change:
     * {@code null} = not answered yet, {@code true} = accepted, {@code false} = rejected.
     */
    private static Boolean htmlAnswerState = null;

    private static float waterLevel = 0f;

    public static MqttService serviceMQTT;

    private State() {
        // Prevent instantiation
    }

    // --- Consistent snapshot for IOhelperDBS ---
    public record Snapshot(
        float waterLevel,
        int valveOpenPercentage,
        int valveCurrentPercentage,
        WorkMode workMode,
        ProblemsState problemsState,
        boolean sendConfirmHtml,
        WorkMode workModeWCS,
        int valveOpenPercentageWCS,
        boolean dbsInactive,
        Boolean htmlAnswerState,
        Boolean htmlAnswerValve,
        HandshakePhase phase,
        HandshakeScope scope
    ) {}

    public record SystemState(
        WorkMode workMode,
        ProblemsState problemsState
    ) {}

    public record WCSio(
        WorkMode workMode,
        ProblemsState problemsState,
        int valveOpenPercentage,
        float waterLevel,
        HandshakePhase phase,
        HandshakeScope scope,
        boolean sendConfirmHtml,
        Boolean htmlAnswerState,
        Boolean htmlAnswerValve,
        WorkMode workModeWCS,
        int valveOpenPercentageWCS
    ) {}

    public record DBSio(
        boolean sendConfirmHtml,
        WorkMode workModeWCS,
        int valveOpenPercentageWCS,
        WorkMode workMode,
        int valveOpenPercentage,
        Boolean htmlAnswerState,
        Boolean htmlAnswerValve,
        HandshakePhase phase,
        HandshakeScope scope
    ) {}

    // --- Getter ---
    public static float getWaterLevel() {
        synchronized (LOCK) {
            return waterLevel;
        }
    }

    public static ProblemsState getProblemsState() {
        synchronized (LOCK) {
            return problemsState;
        }
    }

    public static boolean getSendConfirmHtml() {
        synchronized (LOCK) {
            return sendConfirmHtml;
        }
    }

    public static HandshakePhase getPhase() {
        synchronized (LOCK) {
            return phase;
        }
    }

    public static HandshakeScope getScope() {
        synchronized (LOCK) {
            return scope;
        }
    }

    public static SystemState getSystemState() {
        synchronized (LOCK) {
            return new SystemState(workMode, problemsState);
        }
    }

    public static WCSio getWCSio() {
        synchronized (LOCK) {
            return new WCSio(
                workMode,
                problemsState,
                valveOpenPercentage,
                waterLevel,
                phase,
                scope,
                sendConfirmHtml,
                htmlAnswerState,
                htmlAnswerValve,
                workModeWCS,
                valveOpenPercentageWCS
            );
        }
    }

    public static DBSio getDBSio() {
        synchronized (LOCK) {
            return new DBSio(
                sendConfirmHtml,
                workModeWCS,
                valveOpenPercentageWCS,
                workMode,
                valveOpenPercentage,
                htmlAnswerState,
                htmlAnswerValve,
                phase,
                scope
            );
        }
    }

    public static Snapshot getSnapshot() {
        synchronized (LOCK) {
            return new Snapshot(
                waterLevel,
                valveOpenPercentage,
                valveCurrentPercentage,
                workMode,
                problemsState,
                sendConfirmHtml,
                workModeWCS,
                valveOpenPercentageWCS,
                dbsInactive,
                htmlAnswerState,
                htmlAnswerValve,
                phase,
                scope
            );
        }
    }

    // --- Metodi di aggiornamento atomico ---
    public static void setWaterLevel(float level) {
        synchronized (LOCK) {
            waterLevel = level;
        }
    }

    public static void setValveObj(int percentage) {
        synchronized (LOCK) {
            if (percentage >= 0 && percentage <= 100) {
                valveOpenPercentage = percentage;
            }
        }
    }

    public static void setDbsInactive(boolean inactive) {
        synchronized (LOCK) {
            dbsInactive = inactive;
        }
    }

    public static void applyManualCommand(WorkMode newMode, Integer newValveTarget) {
        synchronized (LOCK) {
            if (newMode != null) {
                workMode = newMode;
                if (phase == HandshakePhase.IDLE) {
                    workModeWCS = newMode;
                }
            }
            if (newValveTarget != null && newValveTarget >= 0 && newValveTarget <= 100) {
                valveOpenPercentage = newValveTarget;
                if (phase == HandshakePhase.IDLE) {
                    valveOpenPercentageWCS = newValveTarget;
                }
            }
        }
    }

    public static void setProblemsState(ProblemsState newProblemsState) {
        synchronized (LOCK) {
            problemsState = newProblemsState;
        }
    }

    public static boolean updateWorkModes(WorkMode newWorkMode, boolean fromWCS) {
        synchronized (LOCK) {
            if (newWorkMode == null) {
                return false;
            }
            if (!fromWCS) {
                workMode = newWorkMode;
                if (phase == HandshakePhase.IDLE) {
                    workModeWCS = newWorkMode;
                }
                return false;
            }

            workModeWCS = newWorkMode;
            if (dbsInactive) {
                workMode = newWorkMode;
                return false;
            }
            if (newWorkMode == workMode && !hasStateScopeLocked()) {
                return false;
            }

            htmlAnswerState = null;
            scope = combineScopeLocked(scope, true);
            phase = HandshakePhase.AWAITING_USER;
            sendConfirmHtml = true;
            return true;
        }
    }

    public static void setWorkMode(WorkMode newWorkMode) {
        synchronized (LOCK) {
            if (newWorkMode != null) {
                workMode = newWorkMode;
                if (phase == HandshakePhase.IDLE) {
                    workModeWCS = newWorkMode;
                }
            }
        }
    }

    public static void setValveOpenPercentage(int newValveOpenPercentage) {
        synchronized (LOCK) {
            if (newValveOpenPercentage >= 0 && newValveOpenPercentage <= 100) {
                valveOpenPercentage = newValveOpenPercentage;
                if (phase == HandshakePhase.IDLE) {
                    valveOpenPercentageWCS = newValveOpenPercentage;
                }
            }
        }
    }

    public static boolean setValveOpenPercentage(int newValveOpenPercentage, boolean fromWCS) {
        synchronized (LOCK) {
            if (newValveOpenPercentage < 0 || newValveOpenPercentage > 100) {
                return false;
            }
            if (!fromWCS) {
                valveOpenPercentage = newValveOpenPercentage;
                if (phase == HandshakePhase.IDLE) {
                    valveOpenPercentageWCS = newValveOpenPercentage;
                }
                return false;
            }

            valveOpenPercentageWCS = newValveOpenPercentage;
            if (dbsInactive) {
                valveOpenPercentage = newValveOpenPercentage;
                return false;
            }
            if (newValveOpenPercentage == valveOpenPercentage && !hasValveScopeLocked()) {
                return false;
            }

            htmlAnswerValve = null;
            scope = combineScopeLocked(scope, false);
            phase = HandshakePhase.AWAITING_USER;
            sendConfirmHtml = true;
            return true;
        }
    }

    public static void setCurrentValvePercentage(int newCurrentValvePercentage) {
        synchronized (LOCK) {
            if (newCurrentValvePercentage >= 0 && newCurrentValvePercentage <= 100) {
                valveCurrentPercentage = newCurrentValvePercentage;
            }
        }
    }

    public static void setHtmlAnswerState(Boolean newHtmlAnswerState) {
        synchronized (LOCK) {
            htmlAnswerState = newHtmlAnswerState;
            advancePhaseIfCompleteLocked(false);
        }
    }

    public static void setHtmlAnswerValve(Boolean newHtmlAnswerValve) {
        synchronized (LOCK) {
            htmlAnswerValve = newHtmlAnswerValve;
            advancePhaseIfCompleteLocked(false);
        }
    }

    public static void setSendConfirmHtml(boolean newSendConfirmHtml) {
        synchronized (LOCK) {
            sendConfirmHtml = newSendConfirmHtml;
            if (!newSendConfirmHtml && phase == HandshakePhase.AWAITING_USER) {
                phase = HandshakePhase.READY_FOR_WCS;
            }
        }
    }

    public static void updateValveHandshake(String handshakeState, String currentScopeName) {
        synchronized (LOCK) {
            htmlAnswerValve = null;
            valveOpenPercentageWCS = valveOpenPercentage;
            scope = removeValveScopeLocked(scope);
            if (scope == HandshakeScope.NONE) {
                resetHandshakeLocked();
            } else if ("VALVE".equalsIgnoreCase(currentScopeName) || "STATE".equalsIgnoreCase(currentScopeName)) {
                advancePhaseIfCompleteLocked(false);
            } else if (handshakeState != null && handshakeState.equalsIgnoreCase(currentScopeName)) {
                sendConfirmHtml = false;
                phase = HandshakePhase.READY_FOR_WCS;
            }
        }
    }

    public static void endHandshake() {
        synchronized (LOCK) {
            if (hasValveScopeLocked()) {
                if (Boolean.TRUE.equals(htmlAnswerValve)) {
                    valveOpenPercentage = valveOpenPercentageWCS;
                } else {
                    valveOpenPercentageWCS = valveOpenPercentage;
                }
            } else {
                valveOpenPercentageWCS = valveOpenPercentage;
            }

            if (hasStateScopeLocked()) {
                if (Boolean.TRUE.equals(htmlAnswerState)) {
                    workMode = workModeWCS;
                } else {
                    workModeWCS = workMode;
                }
            } else {
                workModeWCS = workMode;
            }

            resetHandshakeLocked();
        }
    }

    // --- Helper privati sotto LOCK ---
    private static boolean hasStateScopeLocked() {
        return scope == HandshakeScope.STATE || scope == HandshakeScope.BOTH;
    }

    private static boolean hasValveScopeLocked() {
        return scope == HandshakeScope.VALVE || scope == HandshakeScope.BOTH;
    }

    private static HandshakeScope combineScopeLocked(HandshakeScope current, boolean addState) {
        if (addState) {
            return switch (current) {
                case NONE, STATE -> HandshakeScope.STATE;
                case VALVE, BOTH -> HandshakeScope.BOTH;
            };
        } else {
            return switch (current) {
                case NONE, VALVE -> HandshakeScope.VALVE;
                case STATE, BOTH -> HandshakeScope.BOTH;
            };
        }
    }

    private static HandshakeScope removeValveScopeLocked(HandshakeScope current) {
        return switch (current) {
            case VALVE, NONE -> HandshakeScope.NONE;
            case STATE, BOTH -> HandshakeScope.STATE;
        };
    }

    private static void advancePhaseIfCompleteLocked(boolean forceEnd) {
        if (phase != HandshakePhase.AWAITING_USER) {
            return;
        }
        boolean modeDone = !hasStateScopeLocked() || htmlAnswerState != null;
        boolean valveDone = !hasValveScopeLocked() || htmlAnswerValve != null;
        if (forceEnd || (modeDone && valveDone)) {
            sendConfirmHtml = false;
            phase = HandshakePhase.READY_FOR_WCS;
        }
    }

    private static void resetHandshakeLocked() {
        phase = HandshakePhase.IDLE;
        scope = HandshakeScope.NONE;
        htmlAnswerState = null;
        htmlAnswerValve = null;
        sendConfirmHtml = false;
    }
}