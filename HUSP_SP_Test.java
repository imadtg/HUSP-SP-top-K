package HUSP_SP;

import java.io.IOException;
import java.io.BufferedWriter;
import java.io.FileWriter;
import java.io.PrintStream;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.*;

public class HUSP_SP_Test {

    private static final String CSV_FILE_PATH = "../../datasets/results.csv";

    private static boolean headerWritten = false;
    private static final int TIMEOUT_SECONDS = 1000; // Set your desired timeout per run here

    private static synchronized void appendToCSV(String datasetName, String topKStr, String time, String maxMemory, String huspCount, String candidateCount) {
        try (FileWriter fw = new FileWriter(CSV_FILE_PATH, true);
             BufferedWriter bw = new BufferedWriter(fw);
             java.io.PrintWriter out = new java.io.PrintWriter(bw)) {

            if (!headerWritten) {
                out.println(",Dataset,Top-K,Time (s),Max Memory (MB),HUSPs,Candidates");
                headerWritten = true;
            }
            out.println("," + datasetName + "," + topKStr + "," + time + "," + maxMemory + "," + huspCount + "," + candidateCount);

        } catch (IOException e) {
            System.err.println("Error writing to CSV file: " + e.getMessage());
        }
    }

    public static void main(String[] args) throws IOException {
        if (args.length == 0) {
            System.out.println("Please provide a method choice (1-4 or 0 for none).");
            return;
        }
        try {
            int choice = Integer.parseInt(args[0]); 
            String[] datasets = new String[]{/*"BMS_sequence_utility",*/ "SIGN", "BIBLE", "Kosarak10k", "Leviathan", "Yoochoose", /*"Scalability_10K",*/ "Scalability_80K"};
            int[] topKValues = new int[]{40, 100, 500, 1000, 2000, 5000};  // Test different top-k values

            for (String datasetName : datasets) {
                System.out.println("----------------DB : " + datasetName + "----------------");
                String input = "../../datasets/" + datasetName + ".txt";
                String output = "huspminer.txt";
                if (datasetName.equals("Kosarak10k")) {
                    topKValues = new int[]{10, 20, 30, 40, 50, 60};
                } else if (datasetName.equals("Scalability_80K")) {
                    topKValues = new int[]{1000};//100, 500, 1000, 2000, 5000, 10000};
                } else {
                    topKValues = new int[]{40, 100, 500, 1000, 2000, 5000};
                }

                for (int topK : topKValues) {
                    int currentTopK = topK;

                    ExecutorService executor = Executors.newSingleThreadExecutor();
                    Future<?> future = executor.submit(() -> {
                        HUSP_SP_Algo huspMiner = new HUSP_SP_Algo(input, currentTopK, output, choice);  // Modified constructor
                        try {
                            huspMiner.runAlgo();
                            huspMiner.printStatistics(); // Should print to CMD

                            // Capture the output of printStatistics() for CSV
                            ByteArrayOutputStream baos = new ByteArrayOutputStream();
                            PrintStream originalOut = System.out;
                            System.setOut(new PrintStream(baos));
                            huspMiner.printStatistics(); // Call it again to capture output for CSV
                            System.setOut(originalOut);
                            String statisticsOutput = baos.toString();

                            // Parse the output to extract the values
                            String time = "";
                            String maxMemory = "";
                            String huspCount = "";
                            String candidateCount = "";

                            String[] lines = statisticsOutput.split(System.lineSeparator());
                            for (String line : lines) {
                                if (line.startsWith("time: ")) {
                                    time = line.substring("time: ".length()).trim().split(" ")[0];
                                } else if (line.startsWith("Max memory: ")) {
                                    maxMemory = line.substring("Max memory: ".length()).trim().split(" ")[0];
                                } else if (line.startsWith("HUSPs: ")) {
                                    huspCount = line.substring("HUSPs: ".length()).trim();
                                } else if (line.startsWith("Candidates: ")) {
                                    candidateCount = line.substring("Candidates: ".length()).trim();
                                }
                            }
                            appendToCSV(datasetName, String.valueOf(currentTopK), time, maxMemory, huspCount, candidateCount);

                        } catch (IOException e) {
                            System.err.println("IOException during run for dataset " + datasetName + " with topK=" + currentTopK + ": " + e.getMessage());
                            appendToCSV(datasetName, String.valueOf(currentTopK), "Error", "N/A", "N/A", "N/A (IOError)");
                        }
                    });

                    try {
                        future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                    } catch (TimeoutException e) {
                        System.out.println("Run for dataset " + datasetName + " with topK=" + currentTopK + " timed out after " + TIMEOUT_SECONDS + " seconds.");
                        future.cancel(true); // Interrupt the running thread
                        appendToCSV(datasetName, String.valueOf(currentTopK), String.valueOf(TIMEOUT_SECONDS), "N/A", "N/A", "N/A (Timeout)");
                    } catch (InterruptedException | ExecutionException e) {
                        System.err.println("Error during run for dataset " + datasetName + " with topK=" + currentTopK + ": " + e.getMessage());
                        appendToCSV(datasetName, String.valueOf(currentTopK), "Error", "N/A", "N/A", "N/A (Error)");
                    } finally {
                        executor.shutdownNow();
                    }

                    System.out.println("==>");
                }
            }
        } catch (NumberFormatException e) {
            System.out.println("Invalid input. Please provide an integer between 0 and 4.");
        }
    }
}
