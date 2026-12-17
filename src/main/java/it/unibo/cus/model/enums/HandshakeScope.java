package it.unibo.cus.model.enums;

public enum HandshakeScope {
    NONE,
    STATE,
    VALVE,
    BOTH;

    public boolean includesState() {
        return this == STATE || this == BOTH;
    }

    public boolean includesValve() {
        return this == VALVE || this == BOTH;
    }

    public HandshakeScope withState() {
        return switch (this) {
            case NONE, STATE -> STATE;
            case VALVE, BOTH -> BOTH;
        };
    }

    public HandshakeScope withValve() {
        return switch (this) {
            case NONE, VALVE -> VALVE;
            case STATE, BOTH -> BOTH;
        };
    }

    public HandshakeScope withoutValve() {
        return switch (this) {
            case VALVE, NONE -> NONE;
            case STATE, BOTH -> STATE;
        };
    }
}
