package com.torrenta.ui;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.glass.ui.Application;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(FxToolkit.class)
class MacQuitTest {

    /**
     * {@code setEventHandler} replaces Glass's handler whole: a method the wrapper does not
     * override would drop JavaFX's own behaviour for that event (the colour scheme, activation).
     * A JavaFX upgrade that adds one fails here.
     */
    @Test
    void theHandlerOverridesEveryEventGlassSends() throws NoSuchMethodException {
        List<String> missing = new ArrayList<>();
        for (Method m : Application.EventHandler.class.getDeclaredMethods()) {
            if (!Modifier.isPublic(m.getModifiers()) || Modifier.isStatic(m.getModifiers())) continue;
            Method own = MacQuit.Handler.class.getMethod(m.getName(), m.getParameterTypes());
            if (own.getDeclaringClass() != MacQuit.Handler.class) missing.add(m.getName());
        }
        assertEquals(List.of(), missing);
    }

    @Test
    void quitRunsTheQuitMethodAndEverythingElseGoesToJavaFx() {
        List<String> passedOn = new ArrayList<>();
        Application.EventHandler javafx = new Application.EventHandler() {
            @Override
            public void handleQuitAction(Application app, long time) {
                passedOn.add("quit");
            }

            @Override
            public void handleDidBecomeActiveAction(Application app, long time) {
                passedOn.add("active");
            }

            @Override
            public void handlePreferencesChanged(Map<String, Object> preferences) {
                passedOn.add("preferences");
            }
        };
        AtomicInteger quits = new AtomicInteger();
        MacQuit.Handler handler = new MacQuit.Handler(javafx, quits::incrementAndGet);

        handler.handleQuitAction(null, 0);
        handler.handleDidBecomeActiveAction(null, 0);
        handler.handlePreferencesChanged(Map.of());
        Fx.waitUntil("the quit ran on the FX thread", () -> quits.get() == 1);

        assertEquals(List.of("active", "preferences"), passedOn);
        assertTrue(quits.get() == 1);
    }

    @Test
    void withNoHandlerToWrapNothingIsPassedOn() {
        MacQuit.Handler handler = new MacQuit.Handler(null, () -> {});
        handler.handleDidHideAction(null, 0);
        handler.handlePreferencesChanged(Map.of());
    }
}
