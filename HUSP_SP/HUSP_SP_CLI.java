package HUSP_SP;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

public class HUSP_SP_CLI {
    private static final int EXIT_SUCCESS = 0;
    private static final int EXIT_USAGE_ERROR = 2;
    private static final int EXIT_RUNTIME_ERROR = 1;

    public static void main(String[] args) {
        int exitCode = new HUSP_SP_CLI().run(args);
        System.exit(exitCode);
    }

    private int run(String[] args) {
        try {
            Map<String, String> opts = parseArgs(args);
            if (opts.containsKey("help")) {
                printUsage();
                return EXIT_SUCCESS;
            }

            String input = requireOption(opts, "input");
            String output = requireOption(opts, "output");
            int k = parsePositiveInt(requireOption(opts, "k"), "k");
            int initChoice = parseInt(opts.getOrDefault("init-choice", "0"), "init-choice");

            Path inputPath = Path.of(input).toAbsolutePath();
            if (!Files.exists(inputPath)) {
                System.err.println("Input file not found: " + inputPath);
                return EXIT_USAGE_ERROR;
            }

            HUSP_SP_Algo algo = new HUSP_SP_Algo(inputPath.toString(), k, output, initChoice);
            algo.runAlgo();
            algo.printStatistics();

            Path patternsPath = algo.getLastPatternsFilePath();
            if (patternsPath == null || !Files.exists(patternsPath)) {
                System.err.println("No patterns file was produced.");
                return EXIT_RUNTIME_ERROR;
            }

            Path cwd = Path.of("").toAbsolutePath();
            String reportedPatternsPath = patternsPath.startsWith(cwd)
                    ? cwd.relativize(patternsPath).toString()
                    : patternsPath.toString();

            System.out.println("RESULT_STATUS=OK");
            System.out.println("RESULT_DATASET=" + inputPath);
            System.out.println("RESULT_K=" + k);
            System.out.println("RESULT_INIT_CHOICE=" + initChoice);
            System.out.println("RESULT_OUTPUT=" + Path.of(output).toAbsolutePath());
            System.out.println("RESULT_PATTERNS_FILE=" + reportedPatternsPath);
            System.out.println("RESULT_RUNTIME_SECONDS=" + algo.getLastRuntimeSeconds());
            System.out.println("RESULT_MAX_MEMORY_MB=" + algo.getLastMaxMemoryMb());
            System.out.println("RESULT_CANDIDATES=" + algo.getLastCandidateCount());
            return EXIT_SUCCESS;
        } catch (IllegalArgumentException e) {
            System.err.println("Error: " + e.getMessage());
            printUsage();
            return EXIT_USAGE_ERROR;
        } catch (Exception e) {
            System.err.println("Error: " + e.getMessage());
            e.printStackTrace(System.err);
            return EXIT_RUNTIME_ERROR;
        }
    }

    private static Map<String, String> parseArgs(String[] args) {
        Map<String, String> opts = new HashMap<>();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (!arg.startsWith("--")) {
                throw new IllegalArgumentException("Unexpected argument: " + arg);
            }
            int eq = arg.indexOf('=');
            String key;
            String value;
            if (eq > 2) {
                key = arg.substring(2, eq);
                value = arg.substring(eq + 1);
            } else {
                key = arg.substring(2);
                if (key.equals("help")) {
                    value = "true";
                } else {
                    if (i + 1 >= args.length) {
                        throw new IllegalArgumentException("Missing value for --" + key);
                    }
                    value = args[++i];
                }
            }
            opts.put(key, value);
        }
        return opts;
    }

    private static String requireOption(Map<String, String> opts, String key) {
        String value = opts.get(key);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing required option --" + key);
        }
        return value;
    }

    private static int parsePositiveInt(String raw, String key) {
        int value = parseInt(raw, key);
        if (value <= 0) {
            throw new IllegalArgumentException("--" + key + " must be greater than 0");
        }
        return value;
    }

    private static int parseInt(String raw, String key) {
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid integer for --" + key + ": " + raw);
        }
    }

    private static void printUsage() {
        System.out.println("Usage: java -cp . HUSP_SP.HUSP_SP_CLI --input <file> --k <n> --output <file> [--init-choice <0-4>]");
    }
}
