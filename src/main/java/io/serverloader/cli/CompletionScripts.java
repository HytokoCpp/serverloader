package io.serverloader.cli;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Model.OptionSpec;

/** Генерация скриптов автодополнения из реального дерева picocli, без отдельного списка команд. */
public final class CompletionScripts {

    private CompletionScripts() {
    }

    private record Node(String name, String description, List<String> options,
                        List<Node> children) {
    }

    public static String bash(CommandSpec root) {
        Node node = node(root);
        StringBuilder out = new StringBuilder();
        out.append("#!/usr/bin/env bash\n");
        out.append("# Автодополнение serverloader, сгенерировано из команд самого CLI.\n");
        out.append("# Установка: eval \"$(serverloader completion bash)\" или положите файл в bash_completion.d.\n");
        out.append("_serverloader() {\n");
        int depth = depth(node);
        for (int i = 1; i <= depth; i++) {
            out.append("  local c").append(i).append("=\"${COMP_WORDS[").append(i).append("]}\"\n");
        }
        out.append("  local cur=\"${COMP_WORDS[COMP_CWORD]}\"\n");
        out.append("  local home=\"${SERVERLOADER_HOME:-$HOME/.serverloader}\"\n");
        out.append("  local servers=\"\"\n");
        out.append("  if [ -d \"$home/servers\" ]; then\n");
        out.append("    servers=$(command ls -1 \"$home/servers\" 2>/dev/null)\n");
        out.append("  fi\n");
        out.append("  COMPREPLY=()\n");
        out.append("  local candidates=\"\"\n");
        bashCase(node, 1, "", out, depth);
        out.append("  COMPREPLY=( $(compgen -W \"$candidates\" -- \"$cur\") )\n");
        out.append("}\n");
        out.append("complete -F _serverloader serverloader\n");
        return out.toString();
    }

    private static void bashCase(Node node, int index, String indent, StringBuilder out,
                                 int maxDepth) {
        String var = "c" + index;
        List<Node> children = node.children();
        out.append(indent).append("case \"$").append(var).append("\" in\n");
        out.append(indent).append("  \"\")\n");
        out.append(indent).append("    candidates=\"")
                .append(String.join(" ", names(children))).append(" ")
                .append(String.join(" ", node.options()))
                .append(index > 1 ? " $servers" : "").append("\"\n");
        out.append(indent).append("    ;;\n");
        for (Node child : children) {
            out.append(indent).append("  \"").append(child.name()).append("\")\n");
            if (serverParent(child)) {
                bashServerParent(child, index + 1, indent + "    ", out, maxDepth);
            } else if (child.children().isEmpty() || index >= maxDepth) {
                out.append(indent).append("    candidates=\"")
                        .append(String.join(" ", child.options()))
                        .append(" $servers\"\n");
            } else {
                bashCase(child, index + 1, indent + "    ", out, maxDepth);
            }
            out.append(indent).append("    ;;\n");
        }
        out.append(indent).append("  *)\n");
        out.append(indent).append("    candidates=\"")
                .append(children.isEmpty() ? "" : String.join(" ", names(children)) + " ")
                .append(children.isEmpty() ? "" : String.join(" ", node.options()))
                .append("\"\n");
        out.append(indent).append("    ;;\n");
        out.append(indent).append("esac\n");
    }

    private static void bashServerParent(Node node, int serverIndex, String indent,
                                         StringBuilder out, int maxDepth) {
        String serverVar = "c" + serverIndex;
        String commandVar = "c" + (serverIndex + 1);
        out.append(indent).append("case \"$").append(serverVar).append("\" in\n");
        out.append(indent).append("  \"\")\n");
        out.append(indent).append("    candidates=\"").append(String.join(" ", names(node.children())))
                .append(" ").append(String.join(" ", node.options())).append(" $servers\"\n");
        out.append(indent).append("    ;;\n");
        out.append(indent).append("  *)\n");
        out.append(indent).append("    case \"$").append(commandVar).append("\" in\n");
        out.append(indent).append("      \"\")\n");
        out.append(indent).append("        candidates=\"")
                .append(String.join(" ", names(node.children()))).append(" ")
                .append(String.join(" ", node.options())).append(" $servers\"\n");
        out.append(indent).append("        ;;\n");
        for (Node child : node.children()) {
            out.append(indent).append("      \"").append(child.name()).append("\")\n");
            if (child.children().isEmpty() || serverIndex + 1 >= maxDepth) {
                out.append(indent).append("        candidates=\"")
                        .append(String.join(" ", child.options())).append(" $servers\"\n");
            } else {
                bashCase(child, serverIndex + 2, indent + "        ", out, maxDepth);
            }
            out.append(indent).append("        ;;\n");
        }
        out.append(indent).append("      *)\n");
        out.append(indent).append("        candidates=\"\"\n");
        out.append(indent).append("        ;;\n");
        out.append(indent).append("    esac\n");
        out.append(indent).append("    ;;\n");
        out.append(indent).append("esac\n");
    }

    private static boolean serverParent(Node node) {
        return ("props".equals(node.name()) || "worlds".equals(node.name()))
                && !node.children().isEmpty();
    }

    public static String zsh(CommandSpec root) {
        Node node = node(root);
        StringBuilder out = new StringBuilder();
        out.append("#compdef serverloader\n");
        out.append("# Автодополнение serverloader, сгенерировано из команд самого CLI.\n");
        out.append("_serverloader() {\n");
        out.append("  local -a commands\n");
        zshCase(node, 2, "  ", out);
        out.append("}\n");
        out.append("_serverloader \"$@\"\n");
        return out.toString();
    }

    private static void zshCase(Node node, int wordIndex, String indent, StringBuilder out) {
        out.append(indent).append("case \"${words[").append(wordIndex).append("]}\" in\n");
        out.append(indent).append("  \"\")\n");
        out.append(indent).append("    commands=(")
                .append(describe(node.children())).append(")\n");
        out.append(indent).append("    _describe 'command' commands\n");
        out.append(indent).append("    ;;\n");
        for (Node child : node.children()) {
            out.append(indent).append("  \"").append(child.name()).append("\")\n");
            if (serverParent(child)) {
                zshServerParent(child, wordIndex + 1, indent + "    ", out);
            } else if (child.children().isEmpty()) {
                out.append(indent).append("    _files\n");
            } else {
                zshCase(child, wordIndex + 1, indent + "    ", out);
            }
            out.append(indent).append("    ;;\n");
        }
        out.append(indent).append("  *)\n");
        if (node.children().isEmpty()) {
            out.append(indent).append("    _files\n");
        } else {
            out.append(indent).append("    commands=(").append(describe(node.children()))
                    .append(")\n");
            out.append(indent).append("    _describe 'command' commands\n");
        }
        out.append(indent).append("    ;;\n");
        out.append(indent).append("esac\n");
    }

    private static void zshServerParent(Node node, int serverIndex, String indent,
                                        StringBuilder out) {
        out.append(indent).append("if (( CURRENT <= ").append(serverIndex).append(" )); then\n");
        out.append(indent).append("  commands=(").append(describe(node.children())).append(")\n");
        out.append(indent).append("  _describe 'command' commands\n");
        out.append(indent).append("  _files\n");
        out.append(indent).append("elif (( CURRENT > ").append(serverIndex).append(" )); then\n");
        out.append(indent).append("  case \"${words[").append(serverIndex + 1).append("]}\" in\n");
        out.append(indent).append("    \"\")\n");
        out.append(indent).append("      commands=(").append(describe(node.children())).append(")\n");
        out.append(indent).append("      _describe 'command' commands\n");
        out.append(indent).append("      ;;\n");
        out.append(indent).append("    *)\n");
        out.append(indent).append("      _files\n");
        out.append(indent).append("      ;;\n");
        out.append(indent).append("  esac\n");
        out.append(indent).append("fi\n");
    }

    private static String describe(List<Node> nodes) {
        List<String> values = new ArrayList<>();
        for (Node node : nodes) {
            values.add("'" + node.name() + ":" + escape(node.description()) + "'");
        }
        return String.join(" ", values);
    }

    public static String fish(CommandSpec root) {
        Node node = node(root);
        StringBuilder out = new StringBuilder();
        out.append("# Автодополнение serverloader, сгенерировано из команд самого CLI.\n");
        out.append("# Установка: serverloader completion fish | source\n");
        out.append("complete -c serverloader -f\n");
        for (String option : node.options()) {
            fishOption(out, option, "__fish_use_subcommand");
        }
        fishCommands(out, node, "root", "__fish_use_subcommand");
        return out.toString();
    }

    private static void fishCommands(StringBuilder out, Node node, String path, String condition) {
        for (Node child : node.children()) {
            out.append("complete -c serverloader -n '").append(condition)
                    .append("' -a '").append(child.name()).append("' -d '")
                    .append(fishEscape(child.description())).append("'\n");
            String childCondition = "__fish_seen_subcommand_from " + child.name();
            for (String option : child.options()) {
                fishOption(out, option, childCondition);
            }
            if (!child.children().isEmpty()) {
                String children = String.join(" ", names(child.children()));
                String parentCondition = childCondition
                        + "; and not __fish_seen_subcommand_from " + children;
                fishCommands(out, child, path + "/" + child.name(), parentCondition);
            }
        }
    }

    private static void fishOption(StringBuilder out, String option, String condition) {
        if (option.startsWith("--")) {
            out.append("complete -c serverloader -n '").append(condition)
                    .append("' -l ").append(option.substring(2)).append('\n');
        } else if (option.startsWith("-")) {
            out.append("complete -c serverloader -n '").append(condition)
                    .append("' -s ").append(option.substring(1)).append('\n');
        }
    }

    private static List<String> names(List<Node> nodes) {
        return nodes.stream().map(Node::name).toList();
    }

    private static int depth(Node node) {
        int result = 0;
        for (Node child : node.children()) {
            result = Math.max(result, depth(child));
        }
        return result + 1;
    }

    private static Node node(CommandSpec spec) {
        Set<String> options = new LinkedHashSet<>();
        for (OptionSpec option : spec.options()) {
            options.addAll(List.of(option.names()));
        }
        List<Node> children = new ArrayList<>();
        for (Map.Entry<String, picocli.CommandLine> entry : spec.subcommands().entrySet()) {
            CommandSpec child = entry.getValue().getCommandSpec();
            if (child.name() != null && !child.name().isBlank()) {
                children.add(node(child));
            }
        }
        String description = spec.usageMessage().description().length == 0 ? ""
                : spec.usageMessage().description()[0];
        return new Node(spec.name(), description, List.copyOf(options), List.copyOf(children));
    }

    private static String escape(String text) {
        return text == null ? "" : text.replace("'", "'\\''").replace("\n", " ");
    }

    private static String fishEscape(String text) {
        return text == null ? "" : text.replace("\\", "\\\\").replace("'", "\\'")
                .replace("\n", " ");
    }
}
