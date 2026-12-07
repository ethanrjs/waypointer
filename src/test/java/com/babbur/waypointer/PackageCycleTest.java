package com.babbur.waypointer;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The top-level packages of {@code src/main} (core, codec, config, crystal, dungeon, ...) must form
 * a layered graph: no package may reach itself through the packages it uses. Sub-packages count
 * as part of their top-level package.
 */
class PackageCycleTest {

    private static final Path MAIN_SOURCES =
            Path.of(System.getProperty("waypointer.projectDir", "."), "src", "main", "java");
    private static final String BASE = "com.babbur.waypointer";
    private static final Pattern PACKAGE = Pattern.compile("^package\\s+([\\w.]+);", Pattern.MULTILINE);
    /** Any mention of one of the mod's classes, imported or written out in full. */
    private static final Pattern REFERENCE =
            Pattern.compile("(?<![\\w.])(" + Pattern.quote(BASE) + "(?:\\.[a-z]\\w*)*)\\.[A-Z]\\w*");
    private static final Pattern COMMENT_OR_STRING =
            Pattern.compile("//[^\\n]*|/\\*.*?\\*/|'(?:[^'\\\\\\n]|\\\\.)'|\"(?:[^\"\\\\\\n]|\\\\.)*\"",
                    Pattern.DOTALL);

    @Test
    void mainPackagesHaveNoDependencyCycles() throws IOException {
        Map<String, Map<String, Set<String>>> edges = dependencyGraph();
        assertTrue(edges.size() > 5, "expected to scan the mod's packages, found " + edges.keySet());

        List<List<String>> cycles = stronglyConnected(edges).stream().filter(group -> group.size() > 1).toList();
        assertTrue(cycles.isEmpty(), () -> describe(cycles, edges));
    }

    @Test
    void cycleDetectionFindsALoop() {
        Map<String, Map<String, Set<String>>> edges = new TreeMap<>();
        edges.computeIfAbsent("a", key -> new TreeMap<>()).put("b", Set.of());
        edges.computeIfAbsent("b", key -> new TreeMap<>()).put("c", Set.of());
        edges.computeIfAbsent("c", key -> new TreeMap<>()).put("a", Set.of());
        edges.computeIfAbsent("c", key -> new TreeMap<>()).put("d", Set.of());

        List<List<String>> groups = stronglyConnected(edges).stream().filter(group -> group.size() > 1).toList();

        assertTrue(groups.size() == 1 && Set.copyOf(groups.get(0)).equals(Set.of("a", "b", "c")),
                () -> "unexpected groups " + groups);
    }

    private static Map<String, Map<String, Set<String>>> dependencyGraph() throws IOException {
        Map<String, Map<String, Set<String>>> edges = new TreeMap<>();
        try (Stream<Path> files = Files.walk(MAIN_SOURCES)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                String source = Files.readString(file, StandardCharsets.UTF_8);
                Matcher declared = PACKAGE.matcher(source);
                if (!declared.find() || !declared.group(1).startsWith(BASE)) continue;
                String from = topLevel(declared.group(1));
                Matcher reference = REFERENCE.matcher(COMMENT_OR_STRING.matcher(source).replaceAll(""));
                while (reference.find()) {
                    String to = topLevel(reference.group(1));
                    if (to.equals(from)) continue;
                    edges.computeIfAbsent(from, key -> new TreeMap<>())
                            .computeIfAbsent(to, key -> new TreeSet<>())
                            .add(file.getFileName().toString());
                }
                edges.computeIfAbsent(from, key -> new TreeMap<>());
            }
        }
        return edges;
    }

    private static String topLevel(String packageName) {
        if (packageName.equals(BASE)) return "(root)";
        String rest = packageName.substring(BASE.length() + 1);
        int dot = rest.indexOf('.');
        return dot < 0 ? rest : rest.substring(0, dot);
    }

    /** Tarjan's algorithm; every returned group with more than one package is a cycle. */
    private static List<List<String>> stronglyConnected(Map<String, Map<String, Set<String>>> edges) {
        Map<String, Integer> index = new HashMap<>();
        Map<String, Integer> low = new HashMap<>();
        Deque<String> stack = new ArrayDeque<>();
        Set<String> onStack = new TreeSet<>();
        List<List<String>> groups = new ArrayList<>();
        for (String start : edges.keySet()) {
            if (!index.containsKey(start)) visit(start, edges, index, low, stack, onStack, groups);
        }
        return groups;
    }

    private static void visit(String node, Map<String, Map<String, Set<String>>> edges,
                              Map<String, Integer> index, Map<String, Integer> low,
                              Deque<String> stack, Set<String> onStack, List<List<String>> groups) {
        index.put(node, index.size());
        low.put(node, index.get(node));
        stack.push(node);
        onStack.add(node);
        for (String next : edges.getOrDefault(node, Map.of()).keySet()) {
            if (!index.containsKey(next)) {
                visit(next, edges, index, low, stack, onStack, groups);
                low.put(node, Math.min(low.get(node), low.get(next)));
            } else if (onStack.contains(next)) {
                low.put(node, Math.min(low.get(node), index.get(next)));
            }
        }
        if (low.get(node).equals(index.get(node))) {
            List<String> group = new ArrayList<>();
            String member;
            do {
                member = stack.pop();
                onStack.remove(member);
                group.add(member);
            } while (!member.equals(node));
            groups.add(group);
        }
    }

    private static String describe(List<List<String>> cycles, Map<String, Map<String, Set<String>>> edges) {
        StringBuilder out = new StringBuilder("Package dependency cycles in src/main:");
        for (List<String> cycle : cycles) {
            out.append("\n  ").append(cycle);
            for (String from : cycle) {
                edges.getOrDefault(from, Map.of()).forEach((to, files) -> {
                    if (cycle.contains(to)) out.append("\n    ").append(from).append(" -> ").append(to)
                            .append(" via ").append(files);
                });
            }
        }
        return out.toString();
    }
}
