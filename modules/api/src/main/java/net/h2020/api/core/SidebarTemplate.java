package net.h2020.api.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One sidebar board loaded from sidebar.yml, with conditional lines and placeholder substitution. */
public final class SidebarTemplate {
    public static final class Line {
        public final String text;
        public final Set<String> when;

        public Line(String text, Set<String> when) {
            this.text = text == null ? "" : text;
            this.when = when == null || when.isEmpty()
                    ? Collections.<String>emptySet()
                    : Collections.unmodifiableSet(new LinkedHashSet<String>(when));
        }
    }

    private static final Pattern VAR = Pattern.compile("%([^%]+)%");
    private static final String TEAMS = "%teams%";

    public final String name;
    public final String title;
    public final List<Line> lines;

    public SidebarTemplate(String name, String title, List<Line> lines) {
        this.name = name;
        this.title = title == null ? "" : title;
        this.lines = lines == null
                ? Collections.<Line>emptyList()
                : Collections.unmodifiableList(new ArrayList<Line>(lines));
    }

    public List<String> render(Map<String, String> vars, Set<String> flags, List<String> teamLines) {
        List<String> out = new ArrayList<String>();
        for (Line line : lines) {
            if (!line.when.isEmpty() && (flags == null || !flags.containsAll(line.when))) continue;
            String text = substitute(line.text, vars);
            if (TEAMS.equals(text)) {
                if (teamLines == null) continue;
                for (String teamLine : teamLines) out.add(finish(substitute(teamLine, vars), out.size()));
                continue;
            }
            out.add(finish(text, out.size()));
        }
        return out;
    }

    public String renderTitle(Map<String, String> vars) {
        return finishPlain(substitute(title, vars));
    }

    private static String finish(String text, int index) {
        String s = finishPlain(text);
        if (!Colors.strip(s).isEmpty()) return s;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i <= index; i++) sb.append("\u00a7r");
        return sb.toString();
    }

    private static String finishPlain(String text) {
        String s = Sidebars.apply(text);
        if (s == null) s = "";
        return Colors.translate(s);
    }

    private static String substitute(String text, Map<String, String> vars) {
        if (text == null) return "";
        if (vars == null || vars.isEmpty() || text.indexOf('%') < 0) return text;
        Matcher m = VAR.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String value = vars.get(m.group(1));
            if (value == null) value = m.group(0);
            m.appendReplacement(sb, Matcher.quoteReplacement(value));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
