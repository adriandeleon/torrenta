package com.torrenta.ui;

import java.util.Locale;

/**
 * The rule of a filter field over a log shown as a list (FIND-03): the Event Log window and the
 * detail pane's Log tab. A line is kept when every word of the query is somewhere in its fields,
 * case aside; an empty query keeps every line. Pure.
 */
final class LogFilter {

    private LogFilter() {}

    /** Whether a line whose fields are {@code fields} passes {@code query}. */
    static boolean matches(String query, String... fields) {
        String q = query.strip();
        if (q.isEmpty()) return true;
        StringBuilder all = new StringBuilder();
        for (String field : fields) {
            all.append(field).append('\n');
        }
        String haystack = all.toString().toLowerCase(Locale.ROOT);
        for (String word : q.toLowerCase(Locale.ROOT).split("\\s+")) {
            if (!haystack.contains(word)) return false;
        }
        return true;
    }
}
