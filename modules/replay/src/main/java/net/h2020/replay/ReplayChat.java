package net.h2020.replay;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.List;

/** Small public helpers for parsing a recording's chat timeline headlessly. */
public final class ReplayChat {
    private ReplayChat() {}

    public static List<String> lines(String gameId) {
        List<String> out = new ArrayList<String>();
        File f = new File(Recorder.dir(), gameId + ".jsonl");
        if (!f.isFile()) return out;
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (!line.contains("\"c\":[")) continue;
                int start = line.indexOf("\"c\":[") + 5;
                List<String> parts = new ArrayList<String>();
                StringBuilder cur = new StringBuilder();
                boolean inStr = false;
                for (int i = start; i < line.length(); i++) {
                    char c = line.charAt(i);
                    if (c == '\\' && inStr && i + 1 < line.length()) {
                        char n = line.charAt(++i);
                        cur.append(n == 'n' ? '\n' : n == 'r' ? '\r' : n == 't' ? '\t' : n);
                        continue;
                    }
                    if (c == '"') {
                        if (inStr) { parts.add(cur.toString()); cur.setLength(0); }
                        inStr = !inStr;
                        continue;
                    }
                    if (!inStr) { if (c == ']') break; continue; }
                    cur.append(c);
                }
                if (parts.isEmpty()) continue;
                out.add((parts.size() > 2 ? parts.get(2) : "chat") + ":"
                        + (parts.get(0).isEmpty() ? "" : parts.get(0) + ":") + (parts.size() > 1 ? parts.get(1) : ""));
            }
        } catch (Throwable ignored) { }
        return out;
    }
}
