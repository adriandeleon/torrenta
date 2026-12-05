package com.torrenta.ui;

import java.nio.file.Path;
import java.util.List;

import javafx.scene.control.ChoiceBox;
import javafx.scene.control.TextField;

import com.torrenta.content.UnsafeContent;
import com.torrenta.store.Settings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SET-16 (Pauta 6.2.0): no row writes the weaker value of an option that switches off a protection;
 * the file may hold one, and Settings then shows it, but never offers it.
 */
@FxTest
class SecurityOptionsFxTest {

    @Test
    void theRulesOfferTheWeakerValueOnlyWhileTheFileHoldsIt() {
        assertEquals(
                List.of(UnsafeContent.SKIP, UnsafeContent.REFUSE), SecurityOptions.unsafeChoices(UnsafeContent.SKIP));
        assertEquals(
                List.of(UnsafeContent.ADD, UnsafeContent.SKIP, UnsafeContent.REFUSE),
                SecurityOptions.unsafeChoices(UnsafeContent.ADD));
        assertTrue(SecurityOptions.domainsAllowed("nas.local torrents.example.org"));
        assertTrue(SecurityOptions.domainsAllowed(""));
        assertFalse(SecurityOptions.domainsAllowed("nas.local *"));
        assertFalse(SecurityOptions.domainsAllowed("*"));
        assertTrue(SecurityOptions.KEYS.contains(Settings.ADD_UNSAFE_CONTENT));
        assertTrue(SecurityOptions.KEYS.contains(Settings.WEBAPI_DOMAINS));
    }

    @Test
    @SuppressWarnings("unchecked")
    void addingFlaggedContentAnywayIsNeverOffered(@TempDir Path dir) {
        SettingsFixture f = SettingsFixture.open(dir);
        try {
            f.page(SettingsWindow.Category.ADDING);
            ChoiceBox<UnsafeContent> row = f.control("settings.adding.unsafe", ChoiceBox.class);
            assertFalse(Fx.call(() -> row.getItems().contains(UnsafeContent.ADD)), "not offered");
        } finally {
            Fx.closeAll();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void aWeakerValueFromTheFileIsShownAndOnceLeftIsGone(@TempDir Path dir) {
        Settings file = Fx.quietSettings(dir);
        file.setAddUnsafeContent("ADD");
        file.setWebApiDomains("*");
        file.saveQuietly();
        SettingsFixture f = SettingsFixture.reopen(dir);
        try {
            f.page(SettingsWindow.Category.ADDING);
            ChoiceBox<UnsafeContent> row = f.control("settings.adding.unsafe", ChoiceBox.class);
            assertEquals(UnsafeContent.ADD, Fx.call(row::getValue), "the file's value shown");
            Fx.run(() -> row.setValue(UnsafeContent.SKIP));
            Fx.pulse();
            assertEquals("SKIP", f.saved().get(Settings.ADD_UNSAFE_CONTENT));
            assertFalse(Fx.call(() -> row.getItems().contains(UnsafeContent.ADD)), "gone once left");

            f.page(SettingsWindow.Category.REMOTE);
            TextField domains = f.control("settings.remote.domains", TextField.class);
            assertEquals("*", Fx.call(domains::getText), "the file's value shown");
            Fx.run(() -> domains.setText("nas.local *"));
            assertEquals("*", f.saved().get(Settings.WEBAPI_DOMAINS), "a * is never written from the row");
            assertTrue(Fx.call(() -> domains.getPseudoClassStates().stream()
                    .anyMatch(p -> p.getPseudoClassName().equals("invalid"))));
            Fx.run(() -> domains.setText("nas.local"));
            assertEquals("nas.local", f.saved().get(Settings.WEBAPI_DOMAINS));
        } finally {
            Fx.closeAll();
        }
    }
}
