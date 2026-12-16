package io.serverloader.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.serverloader.util.Json;
import java.util.ArrayList;
import java.util.List;

/**
 * Профиль запуска: память, Java, JVM- и серверные аргументы. Нужен, чтобы у одного сервера
 * были разные наборы настроек, например «тест» и «прод».
 */
public record Profile(
        String java,
        Memory memory,
        List<String> jvmArgs,
        List<String> serverArgs,
        Integer port,
        boolean autoRestart,
        int restartDelaySec) {

    public static final String AUTO_JAVA = "auto";
    public static final String DEFAULT_NAME = "default";

    public Profile {
        java = java == null || java.isBlank() ? AUTO_JAVA : java.trim();
        memory = memory == null ? Memory.DEFAULT : memory;
        jvmArgs = jvmArgs == null ? List.of() : List.copyOf(jvmArgs);
        serverArgs = serverArgs == null ? List.of() : List.copyOf(serverArgs);
        restartDelaySec = restartDelaySec <= 0 ? 10 : restartDelaySec;
    }

    public static Profile ofMemory(Memory memory) {
        return new Profile(AUTO_JAVA, memory, List.of(), List.of(), null, false, 10);
    }

    public Profile withMemory(Memory newMemory) {
        return new Profile(java, newMemory, jvmArgs, serverArgs, port, autoRestart, restartDelaySec);
    }

    public Profile withJava(String spec) {
        return new Profile(spec, memory, jvmArgs, serverArgs, port, autoRestart, restartDelaySec);
    }

    public Profile withJvmArgs(List<String> args) {
        return new Profile(java, memory, args, serverArgs, port, autoRestart, restartDelaySec);
    }

    public Profile withServerArgs(List<String> args) {
        return new Profile(java, memory, jvmArgs, args, port, autoRestart, restartDelaySec);
    }

    public Profile withPort(Integer newPort) {
        return new Profile(java, memory, jvmArgs, serverArgs, newPort, autoRestart, restartDelaySec);
    }

    public Profile withAutoRestart(boolean enabled) {
        return new Profile(java, memory, jvmArgs, serverArgs, port, enabled, restartDelaySec);
    }

    public Profile withRestartDelay(int seconds) {
        return new Profile(java, memory, jvmArgs, serverArgs, port, autoRestart, seconds);
    }

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("java", java);
        JsonObject memoryJson = new JsonObject();
        memoryJson.addProperty("min", memory.minHuman());
        memoryJson.addProperty("max", memory.maxHuman());
        json.add("memory", memoryJson);
        json.add("jvmArgs", toArray(jvmArgs));
        json.add("serverArgs", toArray(serverArgs));
        if (port != null) {
            json.addProperty("port", port);
        }
        json.addProperty("autoRestart", autoRestart);
        json.addProperty("restartDelaySec", restartDelaySec);
        return json;
    }

    public static Profile fromJson(JsonObject json) {
        if (json == null) {
            return Profile.ofMemory(Memory.DEFAULT);
        }
        Memory memory = Memory.DEFAULT;
        JsonElement memoryElement = json.get("memory");
        if (memoryElement != null && memoryElement.isJsonObject()) {
            JsonObject memoryJson = memoryElement.getAsJsonObject();
            String min = Json.string(memoryJson, "min");
            String max = Json.string(memoryJson, "max");
            if (min != null && max != null) {
                memory = new Memory(Memory.parse(min).maxMb(), Memory.parse(max).maxMb());
            } else if (max != null) {
                memory = Memory.parse(max);
            }
        } else if (memoryElement != null && memoryElement.isJsonPrimitive()) {
            memory = Memory.parse(memoryElement.getAsString());
        }
        return new Profile(
                Json.string(json, "java"),
                memory,
                strings(json, "jvmArgs"),
                strings(json, "serverArgs"),
                json.has("port") && !json.get("port").isJsonNull() ? json.get("port").getAsInt() : null,
                Json.boolValue(json, "autoRestart", false),
                Json.intValue(json, "restartDelaySec", 10));
    }

    private static JsonArray toArray(List<String> values) {
        JsonArray array = new JsonArray();
        values.forEach(array::add);
        return array;
    }

    private static List<String> strings(JsonObject json, String name) {
        JsonElement element = json.get(name);
        if (element == null || !element.isJsonArray()) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        for (JsonElement item : element.getAsJsonArray()) {
            values.add(item.getAsString());
        }
        return values;
    }
}
