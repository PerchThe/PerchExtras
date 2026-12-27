package com.olziedev.togglepvp;

import java.util.function.Consumer;
import java.util.function.Supplier;

public enum PvpState {
    ENABLED,
    DISABLED,
    UNSET;

    public boolean isEnabled() { return this == ENABLED; }
    public boolean isDisabled() { return this == DISABLED; }
    public boolean isUnset() { return this == UNSET; }
    public boolean isSet() { return !isUnset(); }

    public void ifSet(Consumer<PvpState> action) {
        if (isSet()) action.accept(this);
    }

    public PvpState resolveAgainst(PvpState other) {
        if (this.isSet() && other.isSet()) {
            return this.same(other).isEnabled() ? ENABLED : DISABLED;
        }
        return this.orElse(other).isDisabled() ? DISABLED : UNSET;
    }

    public PvpState same(PvpState other) {
        return this == other ? this : UNSET;
    }

    public PvpState orElse(PvpState other) {
        return this.isSet() ? this : other;
    }

    public boolean orElseAs(boolean bool) {
        return this.isSet() ? this == ENABLED : bool;
    }

    public PvpState orGet(Supplier<PvpState> supplier) {
        return this.isSet() ? this : supplier.get();
    }

    public PvpState inverse() {
        return this.isSet() ? (this == ENABLED ? DISABLED : ENABLED) : UNSET;
    }

    public static PvpState ofState(boolean bool) {
        return bool ? ENABLED : DISABLED;
    }
}
