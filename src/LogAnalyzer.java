import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Summarizes an application log, the way you would at the start of an incident.
 *
 * Log line format:
 *   2026-11-26 14:03:12 ERROR [OrderService] Payment gateway timeout after 3000 ms
 *
 * Usage:
 *   java src/LogAnalyzer.java logs/app.log
 *   java src/LogAnalyzer.java logs/app.log --top 3 --since 14:00 --max-errors 10
 *   cat logs/app.log | java src/LogAnalyzer.java -
 *
 * Exit codes (for scripts and cron):
 *   0 = errors at or below --max-errors
 *   1 = more errors than --max-errors
 *   2 = bad arguments or unreadable file
 */
public class LogAnalyzer {

    private static final Pattern LINE = Pattern.compile(
            "^(\\d{4}-\\d{2}-\\d{2}) (\\d{2}):(\\d{2}):(\\d{2}) (INFO|WARN|ERROR) \\[([^\\]]+)\\] (.*)$");

    public static void main(String[] args) {
        Options opt;
        try {
            opt = Options.parse(args);
        } catch (IllegalArgumentException e) {
            System.err.println("error: " + e.getMessage());
            System.err.println("usage: java src/LogAnalyzer.java <file|-> [--top N] [--since HH:MM] [--max-errors N]");
            System.exit(2);
            return;
        }

        List<String> lines;
        try {
            lines = opt.file.equals("-") ? readStdin() : Files.readAllLines(Path.of(opt.file));
        } catch (IOException e) {
            System.err.println("error: cannot read " + opt.file + ": " + e.getMessage());
            System.exit(2);
            return;
        }

        Report r = analyze(lines, opt);
        print(r, opt);
        System.exit(r.errors > opt.maxErrors ? 1 : 0);
    }

    // ---------- analysis ----------

    static final class Report {
        int total, parsed, skipped, errors;
        final Map<String, Integer> byLevel = new LinkedHashMap<>();
        final Map<String, Integer> errorsByHour = new TreeMap<>();
        final Map<String, Integer> errorsByComponent = new TreeMap<>();
        final Map<String, Integer> errorMessages = new LinkedHashMap<>();
        String firstError, lastError;

        Report() {
            byLevel.put("INFO", 0);
            byLevel.put("WARN", 0);
            byLevel.put("ERROR", 0);
        }
    }

    static Report analyze(List<String> lines, Options opt) {
        Report r = new Report();
        for (String line : lines) {
            if (line.isBlank()) continue;
            r.total++;
            Matcher m = LINE.matcher(line);
            if (!m.matches()) {           // stack trace lines, garbage, other formats
                r.skipped++;
                continue;
            }
            String hhmm = m.group(2) + ":" + m.group(3);
            if (opt.since != null && hhmm.compareTo(opt.since) < 0) continue;
            r.parsed++;

            String level = m.group(5);
            r.byLevel.merge(level, 1, Integer::sum);
            if (!level.equals("ERROR")) continue;

            r.errors++;
            String time = m.group(2) + ":" + m.group(3) + ":" + m.group(4);
            if (r.firstError == null) r.firstError = time;
            r.lastError = time;
            r.errorsByHour.merge(m.group(2) + ":00", 1, Integer::sum);
            r.errorsByComponent.merge(m.group(6), 1, Integer::sum);
            r.errorMessages.merge(m.group(6) + " " + normalize(m.group(7)), 1, Integer::sum);
        }
        return r;
    }

    /** "timeout after 3000 ms for order 8841" -> "timeout after N ms for order N" so similar errors group together. */
    static String normalize(String msg) {
        return msg.replaceAll("\\b\\d+\\b", "N");
    }

    // ---------- output ----------

    static void print(Report r, Options opt) {
        System.out.println("== Summary: " + opt.file + (opt.since != null ? " (since " + opt.since + ")" : ""));
        System.out.printf("lines: %d   analyzed: %d   not in log format: %d%n", r.total, r.parsed, r.skipped);
        System.out.printf("INFO: %d   WARN: %d   ERROR: %d%n",
                r.byLevel.get("INFO"), r.byLevel.get("WARN"), r.byLevel.get("ERROR"));
        if (r.errors == 0) {
            System.out.println("\nNo errors.");
            return;
        }
        System.out.printf("first error: %s   last error: %s%n", r.firstError, r.lastError);

        System.out.println("\n== Errors per hour");
        int max = r.errorsByHour.values().stream().mapToInt(Integer::intValue).max().orElse(1);
        for (var e : r.errorsByHour.entrySet()) {
            int bar = Math.max(1, e.getValue() * 40 / max);
            System.out.printf("%s %4d %s%n", e.getKey(), e.getValue(), "#".repeat(bar));
        }

        System.out.println("\n== Errors per component");
        sortedDesc(r.errorsByComponent).forEach(e -> System.out.printf("%5d  %s%n", e.getValue(), e.getKey()));

        System.out.println("\n== Top " + opt.top + " error messages");
        sortedDesc(r.errorMessages).stream().limit(opt.top)
                .forEach(e -> System.out.printf("%5d  %s%n", e.getValue(), e.getKey()));

        if (opt.maxErrors == Integer.MAX_VALUE) {
            System.out.printf("%nresult: %d errors, no threshold set (use --max-errors N) -> exit 0%n", r.errors);
        } else {
            System.out.printf("%nresult: %d errors, threshold %d -> %s%n", r.errors, opt.maxErrors,
                    r.errors > opt.maxErrors ? "ALERT (exit 1)" : "OK (exit 0)");
        }
    }

    static List<Map.Entry<String, Integer>> sortedDesc(Map<String, Integer> map) {
        List<Map.Entry<String, Integer>> list = new ArrayList<>(map.entrySet());
        list.sort((a, b) -> b.getValue() - a.getValue());
        return list;
    }

    static List<String> readStdin() throws IOException {
        List<String> lines = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(System.in))) {
            String l;
            while ((l = in.readLine()) != null) lines.add(l);
        }
        return lines;
    }

    // ---------- arguments ----------

    static final class Options {
        String file;
        int top = 5;
        String since;
        int maxErrors = Integer.MAX_VALUE;

        static Options parse(String[] args) {
            Options o = new Options();
            for (int i = 0; i < args.length; i++) {
                switch (args[i]) {
                    case "--top" -> o.top = number(args, ++i, "--top");
                    case "--max-errors" -> o.maxErrors = number(args, ++i, "--max-errors");
                    case "--since" -> {
                        if (i + 1 >= args.length || !args[i + 1].matches("\\d{2}:\\d{2}")) {
                            throw new IllegalArgumentException("--since needs HH:MM, for example 14:00");
                        }
                        o.since = args[++i];
                    }
                    default -> {
                        if (args[i].startsWith("--")) throw new IllegalArgumentException("unknown option " + args[i]);
                        if (o.file != null) throw new IllegalArgumentException("only one file, got " + args[i]);
                        o.file = args[i];
                    }
                }
            }
            if (o.file == null) throw new IllegalArgumentException("missing log file (use - for stdin)");
            return o;
        }

        private static int number(String[] args, int i, String name) {
            try {
                return Integer.parseInt(args[i]);
            } catch (ArrayIndexOutOfBoundsException | NumberFormatException e) {
                throw new IllegalArgumentException(name + " needs a number");
            }
        }
    }
}
