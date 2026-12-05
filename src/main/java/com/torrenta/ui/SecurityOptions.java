package com.torrenta.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.torrenta.content.UnsafeContent;
import com.torrenta.store.Settings;

/**
 * The options that weaken a protection the app gives (SET-16, Pauta 6.2.0) have no control that can
 * write their weaker value: it exists only as a key in {@code settings.properties}. Adding flagged
 * content anyway ({@code add.unsafeContent=ADD}) switches off the content check's Skip, and a
 * {@code *} in {@code webapi.domains} switches off the {@code Host} check that keeps a website from
 * reaching remote access through DNS rebinding. Settings shows such a value when the file holds it,
 * and never offers it otherwise. Pure.
 */
final class SecurityOptions {

    /** The keys whose weaker value only the file may hold. */
    static final Set<String> KEYS = Set.of(Settings.ADD_UNSAFE_CONTENT, Settings.WEBAPI_DOMAINS);

    private SecurityOptions() {}

    /**
     * The choices the unsafe-content row offers: Skip and Refuse, and Add anyway only while the file
     * holds it, so that leaving it is possible and choosing it again is not.
     */
    static List<UnsafeContent> unsafeChoices(UnsafeContent current) {
        List<UnsafeContent> out = new ArrayList<>();
        if (current == UnsafeContent.ADD) out.add(UnsafeContent.ADD);
        out.add(UnsafeContent.SKIP);
        out.add(UnsafeContent.REFUSE);
        return out;
    }

    /** Whether the domains row may write {@code text}: any name but the {@code *} that allows every name. */
    static boolean domainsAllowed(String text) {
        for (String name : text.trim().split("[\\s,]+")) if (name.equals("*")) return false;
        return true;
    }
}
