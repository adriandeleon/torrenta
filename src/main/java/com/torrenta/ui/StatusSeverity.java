package com.torrenta.ui;

import java.util.Locale;

import com.torrenta.engine.EngineEvent;

/**
 * A status message's severity from its catalogue key (MLOG-05, Pauta 6.2.0), Editora's rule: a
 * {@code status.*} key whose last segment says {@code fail} or {@code error} is an error, one that
 * says {@code cannot} or {@code invalid} a warning, any other information. A new message is named to
 * fit, so the echo line's colour and the Message Log's never depend on the caller remembering. Pure.
 */
final class StatusSeverity {

    private StatusSeverity() {}

    static EngineEvent.Level ofKey(String key) {
        if (!key.startsWith("status.")) return EngineEvent.Level.INFO;
        String last = key.substring(key.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        if (last.contains("fail") || last.contains("error")) return EngineEvent.Level.ERROR;
        if (last.contains("cannot") || last.contains("invalid")) return EngineEvent.Level.WARNING;
        return EngineEvent.Level.INFO;
    }
}
