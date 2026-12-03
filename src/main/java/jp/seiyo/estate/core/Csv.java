package jp.seiyo.estate.core;

import java.util.*;

final class Csv {
    static List<List<String>> parse(String text) {
        String s = text.startsWith("﻿") ? text.substring(1) : text;
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i <= s.length(); i++) {
            char c = i < s.length() ? s.charAt(i) : '\n';
            if (quoted && i < s.length()) {
                if (c != '"') field.append(c);
                else if (i + 1 < s.length() && s.charAt(i + 1) == '"') { field.append('"'); i++; }
                else quoted = false;
            } else if (c == '"') quoted = true;
            else if (c == ',') { row.add(field.toString()); field.setLength(0); }
            else if (c == '\n' || c == '\r') {
                row.add(field.toString());
                field.setLength(0);
                if (row.stream().anyMatch(x -> !x.isBlank())) rows.add(row);
                row = new ArrayList<>();
            } else field.append(c);
        }
        return rows;
    }
}
