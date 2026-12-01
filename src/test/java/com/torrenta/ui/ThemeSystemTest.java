package com.torrenta.ui;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** "Follow the system" is a theme choice (ICON-16, Pauta 6.2.0). */
class ThemeSystemTest {

    @Test
    void theSystemChoiceIsEditorasLightOrDarkAsTheDesktopIs() {
        assertEquals(Theme.EDITORA_DARK, Theme.forSetting(Theme.SYSTEM, true));
        assertEquals(Theme.EDITORA_LIGHT, Theme.forSetting(Theme.SYSTEM, false));
        assertEquals(Theme.NORD_LIGHT, Theme.forSetting("nord-light", true), "a theme named is that theme");
        assertEquals(Theme.DEFAULT, Theme.forSetting("no-such-theme", false));
    }

    @Test
    void thePickerListsTheSystemFirstThenEveryTheme() {
        List<String> values = Theme.settingValues();
        assertEquals(Theme.SYSTEM, values.getFirst());
        assertEquals(Theme.values().length + 1, values.size());
        assertEquals(com.torrenta.i18n.Messages.tr("theme.system"), Theme.label(Theme.SYSTEM));
        assertEquals(Theme.NORD_DARK.displayName(), Theme.label("nord-dark"));
    }
}
