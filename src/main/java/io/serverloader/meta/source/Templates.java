package io.serverloader.meta.source;

import io.serverloader.cli.ServerLoaderException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Подстановка {переменных} в URL-шаблонах из каталога ядер. */
public final class Templates {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([a-zA-Z0-9_.]+)}");

    private Templates() {
    }

    public static String expand(String template, Map<String, String> variables) {
        if (template == null) {
            throw new ServerLoaderException("В каталоге ядра не задан шаблон URL");
        }
        Map<String, String> values = new HashMap<>();
        variables.forEach((key, value) -> values.put(key, value == null ? "" : value));
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String key = matcher.group(1);
            String value = values.get(key);
            if (value == null) {
                throw new ServerLoaderException("В шаблоне URL '" + template + "' неизвестная переменная {"
                        + key + "}. Доступные: " + String.join(", ", values.keySet()));
            }
            matcher.appendReplacement(result, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    /** Первое имя, подходящее под regex; если ничего не подошло — понятная ошибка со списком. */
    public static String pick(List<String> names, String regex, String what) {
        if (regex == null || regex.isBlank()) {
            if (names.isEmpty()) {
                throw new ServerLoaderException("Источник не отдал ни одного файла для " + what);
            }
            return names.getFirst();
        }
        Pattern pattern = Pattern.compile(regex);
        for (String name : names) {
            if (pattern.matcher(name).find()) {
                return name;
            }
        }
        throw new ServerLoaderException("Среди " + what + " нет файла под '" + regex + "': "
                + String.join(", ", names));
    }

    public static String stripPrefix(String value, String prefix) {
        if (prefix == null || prefix.isBlank()) {
            return value;
        }
        return value.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT))
                ? value.substring(prefix.length())
                : value;
    }
}
