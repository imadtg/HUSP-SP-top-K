package HUSP_SP;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.Scanner;
import java.util.HashMap;


public class HUSP_SP_Algo {
    /*private static int recursionDepth = 0;
    private static int maxDepth = 0;*/
    // % of threshold * databaseUtility
    protected double threshold;
    // test dataset
    protected String pathname;

    private int initStrategy;

    public int dbSize;
    public Long totalUtil;
    public int totalSeqLength;
    public double avgSeqLength;
    public int maxSeqLen;
    public static final double MINIMPROV = 1;
    public double improvRate;
    public int initial_utility_stop;
    public long initStartTime;
    public long initMinTime;
    private int max_depth;
    public int iterations;
    public int oldUtil;
    public int olderUtil;
    public boolean prnt;
    public static final double ALPHA = 0.5;
    public static final int N_STAGNATION = 1500;
    public int m = 100;  // number of initial sequences to seed
    public int n = 50;   // number of stagnation generations allowed before stop

    private int stagnationCounter = 0;
    private int maxStagnationIterations = 1000; // Adjust based on your needs
    private int lastBestUtility = 0;

    private int adaptiveUtilityThreshold = 0;
    private int iterationsSinceLastUpdate = 0;
    private int ADAPTATION_INTERVAL = 100;

    public String algoName = "TKHUSP-Miner-";

    protected long huspNum;
    protected long candidateNum;
    protected long candidateNum2;
//    protected long deletedTimes;

    protected boolean isDebug;
    protected boolean exportHUSPs = false;
    protected ArrayList<String> patterns;
    protected boolean isWriteToFile;
    protected String output;

    protected long currentTime;

    protected boolean[] isRemove;
    boolean DBUpdated;
    private Path lastPatternsFilePath;
    private double lastRuntimeSeconds;
    private double lastMaxMemoryMb;
    private long lastCandidateCount;

    protected BufferedWriter writer;
//    ArrayList<ULinkList> uLinkListDB = new ArrayList<ULinkList>();
    ULinkList[] uLinkListDB;
    ArrayList<Integer> prefix;
    protected Boolean firstPEU;

    /**
     * Set the WSU and LastID
     *
     * @author wsgan
     */
    protected class LastId {
        public int swu;
        public ULinkList uLinkList;

        public LastId(int swu, ULinkList uLinkList) {
            this.swu = swu;
            this.uLinkList = uLinkList;
        }
    }

    private int k;
    protected ArrayList<HUSPPattern> topKList = new ArrayList<>();
    protected ArrayList<HUSPPattern> initialTKList = new ArrayList<>();

    protected int minUtility;

    public class HUSPPattern implements Comparable<HUSPPattern> {
        public List<Integer> sequence;
        public int utility;

        public HUSPPattern(List<Integer> sequence, int utility) {
            this.sequence = new ArrayList<>(sequence);
            this.utility = utility;
        }

        public List<Integer> getPattern() {
            return sequence;
        }

        @Override
        public int compareTo(HUSPPattern o) {
            return Integer.compare(this.utility, o.utility);  // Ascending
        }

        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();
            sb.append("<");
            boolean newItemset = true;

            for (int i = 0; i < sequence.size(); i++) {
                int item = sequence.get(i);
                if (item == -1) {
                    sb.append("}, {");  // end previous itemset, start new one
                    newItemset = true;
                } else {
                    if (newItemset) {
                        sb.append("{").append(item);
                        newItemset = false;
                    } else {
                        sb.append(" ").append(item);
                    }
                }
            }

            if (!newItemset) {
                sb.append("}");
            }

            sb.append(">");

            sb.append(" Utility: ").append(utility);
            return sb.toString();
        }

    }

    /**
     * HUSP-Miner
     *
     * @param pathname
     * @param threshold
     * @param output
     */
    public HUSP_SP_Algo(String pathname, int k, String output, int choice) {
        this.pathname = pathname;
        this.k = k;
        this.patterns = new ArrayList<>();
        for (int i = 0; i < k; i++) {
            topKList.add(new HUSPPattern(new ArrayList<>(List.of(-1)), 0));
            initialTKList.add(new HUSPPattern(new ArrayList<>(List.of(-1)), 0));
        }
        minUtility = 0;
        initStrategy = choice;

        huspNum = 0;
        candidateNum = 0;
        candidateNum2 = 0;
        totalSeqLength = 0;
        maxSeqLen = 0;
        improvRate = MINIMPROV;

        isDebug = true;
        isWriteToFile = true;
        this.output = output;
    }

    /**
     * Run HUSP-Miner
     */
    public void runAlgo() throws IOException {
        if (isWriteToFile) patterns = new ArrayList<String>();
        lastPatternsFilePath = null;
        lastRuntimeSeconds = 0.0;
        lastMaxMemoryMb = 0.0;
        lastCandidateCount = 0L;

        currentTime = System.currentTimeMillis();

        // reset maximum memory
        MemoryLogger.getInstance().reset();
//        HashMap<Integer, Integer> mapItemSWU = new HashMap<>();
//        getDBFromTxt(pathname, mapItemSWU);
//        long l = System.currentTimeMillis();
        getDBFromTxt_Reduce(pathname);
//        System.out.println(System.currentTimeMillis() - l);
        MemoryLogger.getInstance().checkMemory();
        // call the mining function
        firstUSpan();

        MemoryLogger.getInstance().checkMemory();
        lastRuntimeSeconds = (System.currentTimeMillis() - currentTime) / 1000.0;
        lastMaxMemoryMb = MemoryLogger.getInstance().getMaxMemory();
        lastCandidateCount = candidateNum + candidateNum2;
        //System.out.println("Max memory: " + MemoryLogger.getInstance().getMaxMemory() + " MB");
        if (isWriteToFile) writeToFile();
    }

    void getDBFromTxt_Reduce(String fileName) throws IOException {
        Map<Integer, Integer> mapItemToSWU = new HashMap<>();
        ArrayList<UItem[]> rawDB = new ArrayList<>();
        totalUtil = 0L;
        dbSize = 0;
        BufferedReader myInput = null;
        String thisLine;
        try {
            // prepare the object for reading the file
            myInput = new BufferedReader(new InputStreamReader(new FileInputStream(new File(fileName))));
            // for each line (transaction) until the end of file
            while ((thisLine = myInput.readLine()) != null) {
                // if the line is a comment, is  empty or is a kind of metadata, skip it
                if (thisLine.isEmpty() == true || thisLine.charAt(0) == '#' || thisLine.charAt(0) == '%' || thisLine.charAt(0) == '@') {
                    continue;
                }

                HashSet<Integer> consideredItems = new HashSet<>();
                // split the transaction according to the " " separator
                String tokens[] = thisLine.split(" ");
                int seqLen;
                if (tokens[tokens.length - 3].equals("-2")) {
                    seqLen = tokens.length - 4;
                }
                else seqLen = tokens.length - 3;
                UItem[] uItems = new UItem[seqLen];
                totalSeqLength += seqLen;
                if (maxSeqLen < seqLen) maxSeqLen = seqLen;

                String sequenceUtilityString = tokens[tokens.length - 1];
                int positionColons = sequenceUtilityString.indexOf(':');
                int sequenceUtility = Integer.parseInt(sequenceUtilityString.substring(positionColons + 1));
                totalUtil += sequenceUtility;
                dbSize++;

                // Then read each token from this sequence (except the last three tokens
                // which are -1 -2 and the sequence utility)
                for (int i = 0; i <= seqLen - 1; i++) {
                    String currentToken = tokens[i];
                    // if the current token is not -1
                    if (currentToken.length() == 0)
                        continue;
                    if (currentToken.charAt(0) != '-') {
                        // find the left brack
                        int positionLeftBracketString = currentToken.indexOf('[');
                        // get the item
                        String itemString = currentToken.substring(0, positionLeftBracketString);
                        int item = Integer.parseInt(itemString);

                        String itemUtility = currentToken.substring(positionLeftBracketString + 1, currentToken.length() - 1);
                        int utility = Integer.parseInt(itemUtility);

                        uItems[i] = new UItem(item, utility);

                        if (!consideredItems.contains(item)) {
                            consideredItems.add(item);
                            Integer swu = mapItemToSWU.get(item);

                            // add the utility of sequence utility to the swu of this item
                            swu = (swu == null) ? sequenceUtility : swu + sequenceUtility;
                            mapItemToSWU.put(item, swu);
                        }
                    } else {
                        uItems[i] = new UItem(-1, -1);
                    }
                }

                rawDB.add(uItems);
            }
        } catch (Exception e) {
            // catches exception if error while reading the input file
            e.printStackTrace();
        } finally {
            if (myInput != null) {
                myInput.close();
            }
        }
        avgSeqLength = (double) totalSeqLength / dbSize;
        //System.out.println("totalUtil="+totalUtil+" dbSize="+dbSize);
        //System.out.println("maxSeqLen="+maxSeqLen+", avgSeqLength="+avgSeqLength);
        //minUtility = (int) (totalUtil * threshold);
        System.out.println("✅ k = "+k);
        MemoryLogger.getInstance().checkMemory();

        /***********trans rawDB to designed seq data structure**********/
        ArrayList<ULinkList> uLinkListDBs = new ArrayList<ULinkList>();
        int maxItemName = 0;
        int maxSequenceLength = 0;
        Iterator<UItem[]> listIterator = rawDB.iterator();
        while (listIterator.hasNext()) {
            UItem[] uItems = listIterator.next();
            ArrayList<UItem> newItems = new ArrayList<>();
            int seqIndex = 0;
            HashMap<Integer, ArrayList<Integer>> tempHeader = new HashMap<>();
            BitSet tempItemSetIndices = new BitSet(uItems.length);
            for (UItem uItem : uItems) {
                if(uItem == null)
                    continue;
                int item = uItem.itemName();
                if (item != -1) {
                    if (mapItemToSWU.get(item) >= minUtility) {
                        newItems.add(uItem);
                        if (item > maxItemName)
                            maxItemName = item;
                        if (tempHeader.containsKey(item))
                            tempHeader.get(item).add(seqIndex++);
                        else {
                            ArrayList<Integer> list = new ArrayList<>();
                            list.add(seqIndex++);
                            tempHeader.put(item, list);
                        }
                    }
                }
                else
                    tempItemSetIndices.set(seqIndex);
            }
            int size = newItems.size();
            if (size > 0) {
                if (size > maxSequenceLength)
                    maxSequenceLength = size;
                ULinkList uLinkList = new ULinkList();
                uLinkList.seq = newItems.toArray(new UItem[size]);
                uLinkList.remainingUtility = new int[size];
                uLinkList.itemSetIndex = tempItemSetIndices;


//                uLinkList.headTable = new itemAndIndices[tempHeader.size()];
                uLinkList.header = new int[tempHeader.size()];
                uLinkList.headerIndices = new Integer[tempHeader.size()][];
                int hIndex = 0;
                for (Map.Entry<Integer, ArrayList<Integer>> entry : tempHeader.entrySet()) {
                    uLinkList.header[hIndex++] = entry.getKey();
//                    uLinkList.headTable.put(entry.getKey(), entry.getValue().toArray(new Integer[entry.getValue().size()]));
                }
                Arrays.sort(uLinkList.header);
                for (int i = 0; i < uLinkList.header.length; i++) {
                    int cItem = uLinkList.header[i];
                    ArrayList<Integer> indices = tempHeader.get(cItem);
                    uLinkList.headerIndices[i] = indices.toArray(new Integer[indices.size()]);
                }

                uLinkListDBs.add(uLinkList);
            }
//            listIterator.remove();
        }
        prefix = new ArrayList<Integer>(maxSequenceLength);
        isRemove = new boolean[maxItemName + 1];
        uLinkListDB =  uLinkListDBs.toArray(new ULinkList[uLinkListDBs.size()]);
        MemoryLogger.getInstance().checkMemory();


        /*for (Map.Entry<Integer, Integer> e : mapItemToSWU.entrySet()) {
            System.out.println("item="+e.getKey()+", SWU= "+e.getValue());
        }*/

    }


    /**
     * Write to file
     */
    protected void writeToFile() {
        //Collections.sort(patterns);
        //WriteFile.WriteFileByCharBuffer(this.output, patterns);
    }

    /**
     * First USpan
     */

    void firstUSpan() throws IOException {
    //        for (Map.Entry<Integer, Integer> entry : mapItemSwu.entrySet())
    //            if (entry.getValue() < minUtility) isRemove.set(entry.getKey());
        // remove the invalid item
        firstRemoveItem();
        HashMap<Integer, Integer> mapItemSwu1 = getMapItemSwu();

        LinkedHashMap<Integer, Integer> mapItemToSWU = mapItemSwu1.entrySet().stream()
            .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue())) // sort descending by SWU
            .collect(Collectors.toMap(
                Map.Entry::getKey,
                Map.Entry::getValue,
                (e1, e2) -> e1,               // merge function
                LinkedHashMap::new            // preserves insertion order
            ));


        initializeTopKList(mapItemToSWU);
        //System.out.println("mining starts with minUtility="+minUtility);
        
//        System.out.println(System.currentTimeMillis() - currentTime);
        MemoryLogger.getInstance().checkMemory();
//        System.out.println(MemoryLogger.getInstance().getMaxMemory());
        //System.out.println("mapItemSwu1.size()="+mapItemSwu1.size());
        for (Map.Entry<Integer, Integer> entry : mapItemSwu1.entrySet()) {
            //System.out.println("item="+entry.getKey()+", SWU="+entry.getValue());
            if (entry.getValue() < minUtility) isRemove[entry.getKey()] = true;
        }
//        firstRemoveItem();
        mapItemSwu1.clear();
        // call the function of firstConcatenation
        firstConcatenation();

        int opt = 0;
        exportHUSPs = true;
        if (exportHUSPs) {
            try {
                // Create results directory if it doesn't exist
                File dir = new File("exported_results");
                if (!dir.exists()) dir.mkdirs();

                // Extract dataset name from pathname
                String datasetName = new File(pathname).getName().replace(".txt", "");

                // Construct file path: exported_results/patterns_TKHUSP-Miner-X_DATASET_kY.txt
                String filePath = String.format("exported_results/patterns_%s_%s_k%d.txt", algoName, datasetName, k);

                try (BufferedWriter writer = new BufferedWriter(new FileWriter(filePath, false))) {
                    writer.write("dbSize=" + dbSize + ", k=" + k);
                    writer.newLine();

                    int id = 1;
                    for (HUSPPattern p : topKList) {
                        // Format: 1) 17 -1 143 #UTIL: 37800
                        String patternStr = p.sequence.stream()
                                .map(Object::toString)
                                .collect(Collectors.joining(" "));
                        writer.write(String.format("%d) %s #UTIL: %d", id++, patternStr, p.utility));
                        writer.newLine();
                    }
                }
                lastPatternsFilePath = Path.of(filePath).toAbsolutePath();
                mirrorPatternsToOutput(lastPatternsFilePath);

            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }
/*

    void firstUSpan() throws IOException {
        // Create memory tracker instance
        MemoryTracker memoryTracker = new MemoryTracker();
        
        // Start memory monitoring
        memoryTracker.startMonitoring();
        System.out.println("Memory monitoring started...");
        
        try {
            // Your original algorithm code
            firstRemoveItem();
            HashMap<Integer, Integer> mapItemSwu1 = getMapItemSwu();
            LinkedHashMap<Integer, Integer> mapItemToSWU = mapItemSwu1.entrySet().stream()
                .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
                .collect(Collectors.toMap(
                    Map.Entry::getKey,
                    Map.Entry::getValue,
                    (e1, e2) -> e1,
                    LinkedHashMap::new
                ));
            initializeTopKList(mapItemToSWU);
            
            MemoryLogger.getInstance().checkMemory();
            for (Map.Entry<Integer, Integer> entry : mapItemSwu1.entrySet()) {
                if (entry.getValue() < minUtility) isRemove[entry.getKey()] = true;
            }
            mapItemSwu1.clear();
            firstConcatenation();
            
            // Stop memory monitoring
            memoryTracker.stopMonitoring();
            
            // Print memory usage report
            memoryTracker.printMemoryReport();
            
            // Or get specific values
            System.out.println("Peak memory usage: " + memoryTracker.getPeakMemoryMB() + " MB");
            System.out.println("Additional memory consumed: " + memoryTracker.getAdditionalMemoryMB() + " MB");
            
        } catch (Exception e) {
            // Make sure to stop monitoring even if an exception occurs
            memoryTracker.stopMonitoring();
            throw e;
        }
        
        // Rest of your original code continues here...
        int opt = 0;
        exportHUSPs = true;
        if (exportHUSPs) {
            try {
                File dir = new File("exported_results");
                if (!dir.exists()) dir.mkdirs();
                String datasetName = new File(pathname).getName().replace(".txt", "");
                String filePath = String.format("exported_results/patterns_%s_%s_k%d.txt", algoName, datasetName, k);
                try (BufferedWriter writer = new BufferedWriter(new FileWriter(filePath, true))) {
                    writer.write("dbSize=" + dbSize + ", k=" + k);
                    writer.newLine();
                    int id = 1;
                    for (HUSPPattern p : topKList) {
                        String patternStr = p.sequence.stream()
                                .map(Object::toString)
                                .collect(Collectors.joining(" "));
                        writer.write(String.format("%d) %s #UTIL: %d", id++, patternStr, p.utility));
                        writer.newLine();
                    }
                }
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }
*/
    protected HashMap<Integer, Integer> getMapItemSwu() {
        HashMap<Integer, Integer> mapItemSwu = new HashMap<Integer, Integer>();
        for (ULinkList uLinkList : uLinkListDB) {
            int seqUtility = uLinkList.utility(0) + uLinkList.remainUtility(0);
            for (int item : uLinkList.header) {
                int twu = mapItemSwu.getOrDefault(item, 0);
                mapItemSwu.put(item, seqUtility + twu);
            }
        }

        return mapItemSwu;
    }

    protected HashMap<Integer, Integer> getMapItemTRSU() {
        HashMap<Integer, Integer> mapItemSwu = new HashMap<Integer, Integer>();
        for (ULinkList uLinkList : uLinkListDB) {
            for (int item : uLinkList.header) {
                Integer itemIndex = uLinkList.getItemIndices(item)[0];
                int trsu = uLinkList.utility(itemIndex) + uLinkList.remainUtility(itemIndex);
                int twu = mapItemSwu.getOrDefault(item, 0);
                mapItemSwu.put(item, trsu + twu);
            }
        }

        return mapItemSwu;
    }


    /**
     * First concatenation
     *
     */
     void firstConcatenation() throws IOException {
        HashMap<Integer, Integer> mapItemTRSU = getMapItemTRSU();
        for (Map.Entry<Integer, Integer> entry : mapItemTRSU.entrySet()) {
            if (entry.getValue() >= minUtility) {
                candidateNum += 1;
                int addItem = entry.getKey();
                int sumUtility = 0;
                int upperBound = 0;
                ArrayList<ProjectULinkList> newProjectULinkListDB = new ArrayList<ProjectULinkList>();

                for (ULinkList uLinkList : uLinkListDB) {
                    Integer[] itemIndices = uLinkList.getItemIndices(addItem);
                    if (itemIndices == null)
                        continue;
                    // addItem should be in the transaction
                    int utilityInTXN = 0;
                    int ubInTXN = 0;
                    ArrayList<UPosition> newUPositions = new ArrayList<UPosition>();

                    for (int index : itemIndices) {
                        int curUtility = uLinkList.utility(index);
                        utilityInTXN = Math.max(utilityInTXN, curUtility);
                        ubInTXN = Math.max(ubInTXN, getUpperBound(uLinkList, index, curUtility));
                        newUPositions.add(new UPosition(index, curUtility));
                    }

                    // update the sumUtility and upper-bound
                    if (newUPositions.size() > 0) {
                        newProjectULinkListDB.add(
                                new ProjectULinkList(uLinkList, newUPositions, utilityInTXN));
                        sumUtility += utilityInTXN;
                        upperBound += ubInTXN;
                    }

                }
                //System.out.println("item:"+addItem+", PEU="+upperBound);

                // upperBound >= minUtility
                //System.out.println("utility="+sumUtility);
                if (sumUtility >= minUtility) {
                    ArrayList<Integer> newHUSP = new ArrayList<>(prefix);
                    newHUSP.add(addItem);
                    tryAddToTopK(newHUSP, sumUtility, topKList);
                }
                if (upperBound >= minUtility) {
                    prefix.add(addItem);
                    runHUSPspan(newProjectULinkListDB);
                    prefix.remove(prefix.size() - 1);
                }
            }
        }
    }

    /**
     * Run USpan algorithm
     *
     * @param projectULinkListDB
     */
    protected void runHUSPspan(ArrayList<ProjectULinkList> projectULinkListDB) throws IOException {
        HashMap<Integer, LastId> mapItemExtensionUtility = getMapItemExtensionUtility(projectULinkListDB);
        // remove the item has low RSU
        for (Map.Entry<Integer, LastId> entry : mapItemExtensionUtility.entrySet()) {
            int item = entry.getKey();
            int swu = entry.getValue().swu;
            if (swu < minUtility) {
                isRemove[item] = true;
                DBUpdated = true;
            }
        }

        removeItem(projectULinkListDB);

        // call the iConcatenation function
        HashMap<Integer, LastId> mapItemIConcatenationSwu = getMapItemIConcatenationSwu(projectULinkListDB);
        iConcatenation(projectULinkListDB, mapItemIConcatenationSwu);

        // check the memory usage
        MemoryLogger.getInstance().checkMemory();

        // call the sConcatenation function
        HashMap<Integer, LastId> mapItemSConcatenationSwu = getMapItemSConcatenationSwu(projectULinkListDB);
        sConcatenation(projectULinkListDB, mapItemSConcatenationSwu);


        // check the memory usage
        MemoryLogger.getInstance().checkMemory();

        for (Map.Entry<Integer, LastId> entry : mapItemExtensionUtility.entrySet()) {
            int item = entry.getKey();
            int swu = entry.getValue().swu;
            if (swu < minUtility) {
                isRemove[item] = false;
                DBUpdated = true;
            }
        }

        removeItem(projectULinkListDB);
    }

    /**
     * items appear after prefix in the same itemset in difference sequences;
     * SWU = the sum these sequence utilities for each item as their upper bounds under prefix
     * should not add sequence utility of same sequence more than once
     *
     * @param projectedDB: database
     * @return upper-bound
     */
    protected HashMap<Integer, LastId> getMapItemIConcatenationSwu(ArrayList<ProjectULinkList> projectedDB) {
        HashMap<Integer, LastId> mapItemIConcatenationSwu = new HashMap<Integer, LastId>();
        for (ProjectULinkList projectULinkList : projectedDB) {//iterate through the sequences
            ULinkList uLinkList = projectULinkList.getULinkList();//get this sequence
            ArrayList<UPosition> uPositions = projectULinkList.getUPositions();
            int localSwu = getItemUpperBound(projectULinkList);//calculate PEU for this parent pattern in this sequence

            for (UPosition uPosition : uPositions) {//iterate through the matches of this pattern in this sequence
                int nextItemsetPos = uLinkList.nextItemsetPos(uPosition.index());
                if (nextItemsetPos == -1) //bitset returns -1 if it doesnt find the itemSetIndex.nextSetBit(ind + 1); 
                    nextItemsetPos = uLinkList.length();
                for (int index = uPosition.index() + 1; index < nextItemsetPos; ++index) {//iterate thhrough the current itemset from last item's position till the end of the itemset
                    int item = uLinkList.itemName(index);
                    if (!isRemove[item]) {
                        // only find items in the same itemset, else break
                        LastId lastId = mapItemIConcatenationSwu.get(item);
                        if (lastId == null) {
                            int trsu = get_TRSU(projectULinkList, index);//this TRSU is apparentllya way to calculate PEU from the next concatenated position...
                            mapItemIConcatenationSwu.put(item, new LastId(localSwu - trsu, uLinkList));
                        } else {
                            // should not add sequence utility of same sequence more than once
                            // since many UPosition may have same item, [a b] [a b]
                            if (lastId.uLinkList != uLinkList) {
                                int trsu = get_TRSU(projectULinkList, index);
                                lastId.swu += (localSwu - trsu);
                                lastId.uLinkList = uLinkList;
                            }
                        }
                    }
                }
            }
        }

        return mapItemIConcatenationSwu;
    }

    private int get_TRSU(ProjectULinkList projectULinkList, int index) {
        if (!firstPEU) {
            return 0;
        }
        /*ULinkList lll = new ULinkList();
        lll = projectULinkList.getULinkList();
        System.out.println("pattern and matches for "+lll+" is "+projectULinkList);*/
        ArrayList<UPosition> uPositions = projectULinkList.getUPositions();
        //System.out.println("number of matches"+uPositions+" , index: "+index);
        ULinkList uLinkList = projectULinkList.getULinkList();
        int trsu = 0;
        int pIndex = 0;
        for (UPosition position : uPositions) {
            if (position.index() < index) {
                pIndex = position.index();
            } else {
                break;
            }
        }
        trsu = uLinkList.remainUtility(pIndex) - uLinkList.remainUtility(index - 1);
        //System.out.println("TRSU= "+trsu);
        return trsu >= 0 ? trsu : 0;
    }

    /**
     * items appear from the next itemset after prefix in difference sequences;
     * SWU = sum these sequence utilities for each item as their upper bounds under prefix
     * should not add sequence utility of same sequence more than once
     *
     * @param projectedDB: database
     * @return upper-bound
     */
    protected HashMap<Integer, LastId> getMapItemSConcatenationSwu(ArrayList<ProjectULinkList> projectedDB) {
        HashMap<Integer, LastId> mapItemSConcatenationSwu = new HashMap<Integer, LastId>();
        for (ProjectULinkList projectULinkList : projectedDB) {
            ULinkList uLinkList = projectULinkList.getULinkList();
            ArrayList<UPosition> uPositions = projectULinkList.getUPositions();
            int localSwu = getItemUpperBound(projectULinkList);
            // ....
            int addItemPos = uLinkList.nextItemsetPos(uPositions.get(0).index());

            // two methods to calc swu of s-concatenation
            // first one is to traverse the last positions of items in header,
            // which will not repeat adding swu of item in the same transaction.
//            if (addItemPos != -1 && uLinkList.length() - addItemPos + 1 > uLinkList.headerLength()) {
//                for (int i = 0; i < uLinkList.headerLength(); ++i) {
//                    if (uLinkList.lastPosOfItemByInd(i) >= addItemPos) {
//                        LastId lastId = mapItemSConcatenationSwu.get(uLinkList.header(i));
//                        if (lastId == null) {
//                            mapItemSConcatenationSwu.put(uLinkList.header(i), new LastId(localSwu, uLinkList));
//                        } else {
//                          // update the WSU of lastID
//                            lastId.swu += localSwu;
//                        }
//                    }
//                }
//            } else {
            // the second one is to traverse from the position of next itemset of addItem to
            // the end of transaction, which may repeat adding swu of item in the same transaction.
            for (int index = addItemPos; index < uLinkList.length() && index != -1; ++index) {
                int item = uLinkList.itemName(index);

                if (!isRemove[item]) {
                    LastId lastId = mapItemSConcatenationSwu.get(item);
                    if (lastId == null) {
                        int trsu = get_TRSU(projectULinkList, index);
                        mapItemSConcatenationSwu.put(item, new LastId(localSwu - trsu, uLinkList));
                    } else {
                        // should not add sequence utility of same sequence more than once
                        if (lastId.uLinkList != uLinkList) {
                            int trsu = get_TRSU(projectULinkList, index);
                            lastId.swu += localSwu - trsu;
                            lastId.uLinkList = uLinkList;
                        }
                    }
                }
            }
        }
//        }

        return mapItemSConcatenationSwu;
    }

    /**
     * I-concatenation
     * <p>
     * current item should be larger than last item in prefix
     * avoiding repetition: e.g. <[a a]>, <[a b]> and <[b a]>
     * candidate sequences are evaluated by (prefix utility + remaining utility) (PU)
     *
     * @param projectedDB:              database
     * @param mapItemIConcatenationSwu: upper-bound of addItem
     */
    protected void iConcatenation(ArrayList<ProjectULinkList> projectedDB,HashMap<Integer, LastId> mapItemIConcatenationSwu) throws IOException {
        for (Map.Entry<Integer, LastId> entry : mapItemIConcatenationSwu.entrySet()) {
            if (entry.getValue().swu >= minUtility) {
                candidateNum += 1;
                int addItem = entry.getKey();

                int sumUtility = 0;
                int upperBound = 0;
                ArrayList<ProjectULinkList> newProjectULinkListDB = new ArrayList<ProjectULinkList>();

                for (ProjectULinkList projectULinkList : projectedDB) {
                    ULinkList uLinkList = projectULinkList.getULinkList();
                    ArrayList<UPosition> uPositions = projectULinkList.getUPositions();

                    Integer[] itemIndices = uLinkList.getItemIndices(addItem);

                    /*
                     * 1. addItem should in the header of transaction
                     * 2. addItem should be larger than UPosition (last item in prefix), avoiding
                     * repetition.  e.g. <[a a]>, <[a b]> and <[b a]>
                     */
                    if (itemIndices == null)
                        continue;
                    int utilityInTXN = 0;
                    int ubInTXN = 0;
                    ArrayList<UPosition> newUPositions = new ArrayList<UPosition>();

                    /*
                     * i: index of UPosition (prefix), UPosition contains position and prefix
                     * utility.
                     * addItemInd: position of addItem in transaction, can get item utility.
                     *
                     * addItem should in the same itemset with UPosition (last item of prefix),
                     * which indicates that prefixItemsetIndex == addItemItemsetIndex
                     */
                    int addItemInd;
                    for (int i = 0, j = 0; i < uPositions.size() && j < itemIndices.length; ) {
                        addItemInd = itemIndices[j];
                        UPosition uPosition = uPositions.get(i);
                        int uPositionItemsetIndex = uLinkList.whichItemset(uPosition.index());
                        int addItemItemsetIndex = uLinkList.whichItemset(addItemInd);

                        if (uPositionItemsetIndex == addItemItemsetIndex) {
                            int curUtility = uLinkList.utility(addItemInd) + uPosition.utility();
                            utilityInTXN = Math.max(utilityInTXN, curUtility);
                            ubInTXN = Math.max(ubInTXN, getUpperBound(uLinkList, addItemInd, curUtility));
                            newUPositions.add(new UPosition(addItemInd, curUtility));

                            i++;
                            j++;
                        } else if (uPositionItemsetIndex > addItemItemsetIndex) {
                            j++;
                        } else if (uPositionItemsetIndex < addItemItemsetIndex) {
                            i++;
                        }
                    }

                    // if exist new positions, update the sumUtility and upper-bound
                    if (newUPositions.size() > 0) {
                        newProjectULinkListDB.add(new ProjectULinkList(uLinkList, newUPositions, utilityInTXN));
                        sumUtility += utilityInTXN;
                        upperBound += ubInTXN;
                    }

                }
                if (sumUtility >= minUtility) {
                    ArrayList<Integer> newHUSP = new ArrayList<>(prefix);
                    newHUSP.add(addItem);
                    tryAddToTopK(newHUSP, sumUtility, topKList);
                }
                if (upperBound >= minUtility) {
                    prefix.add(addItem);
                    // call the function
                    runHUSPspan(newProjectULinkListDB);
                    prefix.remove(prefix.size() - 1);
                }
            }
        }
    }

    /**
     * S-concatenation
     * <p>
     * each addItem (candidate item) has multiple index in the sequence
     * each index can be s-concatenation with multiple UPositions before this index
     * but these UPositions s-concatenation with the same index are regarded as one sequence
     * so for each index, choose the UPosition with maximal utility
     * <p>
     * candidate sequences are evaluated by (prefix utility + remaining utility) (PU)
     *
     * @param projectedDB:              database
     * @param mapItemSConcatenationSwu: upper-bound of addItem
     */
    protected void sConcatenation(ArrayList<ProjectULinkList> projectedDB,                                  HashMap<Integer, LastId> mapItemSConcatenationSwu) throws IOException {
        for (Map.Entry<Integer, LastId> entry : mapItemSConcatenationSwu.entrySet()) {
            if (entry.getValue().swu >= minUtility) {
                candidateNum += 1;
                int addItem = entry.getKey();
                int sumUtility = 0;
                int upperBound = 0;
                ArrayList<ProjectULinkList> newProjectULinkListDB = new ArrayList<ProjectULinkList>();

                for (ProjectULinkList projectULinkList : projectedDB) {
                    ULinkList uLinkList = projectULinkList.getULinkList();
                    ArrayList<UPosition> uPositions = projectULinkList.getUPositions();

                    Integer[] itemIndices = uLinkList.getItemIndices(addItem);
                    if (itemIndices == null)  // addItem should be in the transaction
                        continue;
                    int utilityInTXN = 0;
                    int ubInTXN = 0;
                    ArrayList<UPosition> newUPositions = new ArrayList<UPosition>();

                    /*
                     * each addItem has multiple index (will become new UPosition) in the
                     * sequence, each index (will become new UPosition) can be s-concatenation
                     * with multiple UPositions (contain position of last item in prefix)
                     * before this index, but multiple UPositions s-concatenation with the same
                     * index are regarded as one new UPosition, so for each index, choose the
                     * maximal utility of UPositions before this index as prefix utility for
                     * this index.
                     */
                    int maxPositionUtility = 0;  // choose the maximal utility of UPositions
                    int uPositionNextItemsetPos = -1;

                    int addItemInd;
                    for (int i = 0, j = 0; j < itemIndices.length; j++) {
                        addItemInd = itemIndices[j];
                        for (; i < uPositions.size(); i++) {
                            uPositionNextItemsetPos = uLinkList.nextItemsetPos(uPositions.get(i).index());

                            // 1. next itemset should be in transaction
                            // 2. addItem should be after or equal to the next itemset of UPosition
                            if (uPositionNextItemsetPos != -1 && uPositionNextItemsetPos <= addItemInd) {
                                if (maxPositionUtility < uPositions.get(i).utility())
                                    maxPositionUtility = uPositions.get(i).utility();
                            } else {
                                break;
                            }
                        }

                        // maxPositionUtility is initialized outside the loop,
                        // will be the same or larger than before
                        if (maxPositionUtility != 0) {
                            int curUtility = uLinkList.utility(addItemInd) + maxPositionUtility;
                            newUPositions.add(new UPosition(addItemInd, curUtility));
                            utilityInTXN = Math.max(utilityInTXN, curUtility);
                            ubInTXN = Math.max(ubInTXN, getUpperBound(uLinkList, addItemInd, curUtility));
                        }
                    }

                    // if exist new positions, update the sumUtility and upper-bound
                    if (newUPositions.size() > 0) {
                        newProjectULinkListDB.add(
                                new ProjectULinkList(uLinkList, newUPositions, utilityInTXN));

                        sumUtility += utilityInTXN;
                        upperBound += ubInTXN;
                    }

                }

                if (sumUtility >= minUtility) {
                    ArrayList<Integer> newHUSP = new ArrayList<>(prefix);
                    newHUSP.add(-1); newHUSP.add(addItem);
                    //System.out.println("new item is : "+addItem+" , pattern is "+prefix);
                    //System.out.println("sumUtility="+sumUtility+" , minUtility="+minUtility);
                    //System.out.println("new pattern is "+newHUSP);
                    tryAddToTopK(newHUSP, sumUtility, topKList);
                }
                // upperBound >= minUtility
                if (upperBound >= minUtility) {
                    prefix.add(-1);
                    prefix.add(addItem);
                    // call the function
                    runHUSPspan(newProjectULinkListDB);
                    prefix.remove(prefix.size() - 1);
                    prefix.remove(prefix.size() - 1);
                }
            }
        }
    }

    /**
     *
     * Example for check of S-Concatenation
     * <[(3:25)], [(1:32) (2:18) (4:10) (5:8)], [(2:12) (3:40) (5:1)]> 146
     * Pattern: 3 -1 2
     * UPositions: (3:25), (3:40)
     * For
     * addItemInd = firstPosOfItemByName = (2:18)
     *   UPosition = (3:25)
     *   uPositionNextItemsetPos = [(1:32) (2:18) (4:10) (5:8)]
     *   maxPositionUtility = 25
     *   UPosition = (3:40)
     *   uPositionNextItemsetPos = -1 -> break
     * newUPosition = 25 + 18
     * addItemInd = (2:12)
     *   UPosition = (3:40)
     *   uPositionNextItemsetPos = -1 -> break
     * newUPosition = 25 + 12
     * End
     */

    /**
     * PEU
     *
     * @param uLinkList
     * @param index
     * @param curUtility
     * @return
     */
    protected int getUpperBound(ULinkList uLinkList, int index, int curUtility) {
        return curUtility + uLinkList.remainUtility(index);
    }

    /**
     * PEU
     *
     * @param projectULinkList
     * @return
     */
    protected int getItemUpperBound(ProjectULinkList projectULinkList) {
        ULinkList uLinkList = projectULinkList.getULinkList();
        ArrayList<UPosition> uPositions = projectULinkList.getUPositions();
        int upperBound = 0;
        byte count = 0;
        for (UPosition uPosition : uPositions) {
            count++;
            int localPeu = uPosition.utility() + uLinkList.remainUtility(uPosition.index());
            if (localPeu > upperBound) {
                upperBound = localPeu;
                firstPEU = true;
                if (count != 1) {
                    firstPEU = false;
                    break;
                }
            }
        }

        // return upper-bound
        return upperBound;
    }


    /**
     * reset remaining utility for not removed item.
     */
    void firstRemoveItem() {
        for (ULinkList uLinkList : uLinkListDB) {
            int remainingUtility = 0;
            for (int i = uLinkList.length() - 1; i >= 0; --i) {
                int item = uLinkList.itemName(i);

                if (!isRemove[item]) {
                    uLinkList.setRemainUtility(i, remainingUtility);
                    remainingUtility += uLinkList.utility(i);
                }
            }
        }
        DBUpdated = false;
    }

    /**
     * items appear after prefix (including I-Concatenation and S-Concatenation item) in difference
     * sequences;
     * sum these MEU for each item as their upper bounds under prefix
     * PEU = max{position.utility + position.remaining utility}
     * should not add sequence utility of same sequence more than once
     * used for removing items to reduce remaining utility
     */

    /**
     * Get MapItemExtension utility
     *
     * @param projectULinkListDB
     * @return
     */
    protected HashMap<Integer, LastId> getMapItemExtensionUtility(ArrayList<ProjectULinkList> projectULinkListDB) {// this method returns a map mapping each item i to the PEU of our entry pattern t but only in sequences where i appeared after our pattern t, it does not return PEU (t+i).
        HashMap<Integer, LastId> mapItemExtensionUtility = new HashMap<Integer, LastId>();
        for (ProjectULinkList projectULinkList : projectULinkListDB) {
            ULinkList uLinkList = projectULinkList.getULinkList();
            ArrayList<UPosition> uPositions = projectULinkList.getUPositions();
            int swuInT = getItemUpperBound(projectULinkList);

            UPosition uPosition = uPositions.get(0);
            for (int i = uPosition.index() + 1; i < uLinkList.length(); ++i) {
                int item = uLinkList.itemName(i);
                if (!isRemove[item]) {
                    LastId lastId = mapItemExtensionUtility.get(item);
                    if (lastId == null) {
                        mapItemExtensionUtility.put(item, new LastId(swuInT, uLinkList));
                    } else {
                        if (lastId.uLinkList != uLinkList) {
                            lastId.swu += swuInT;
                            lastId.uLinkList = uLinkList;
                        }
                    }
                }
            }
        }

        return mapItemExtensionUtility;
    }


    /**
     * Funtion of removeItem, using the position of remaining utility
     * used for mapItemSwu(swu = position.utility + position.remaining utility)
     *
     * @param projectULinkListDB
     */
    protected void removeItem(ArrayList<ProjectULinkList> projectULinkListDB) {
        if(!DBUpdated)
            return;
        for (ProjectULinkList projectULinkList : projectULinkListDB) {
            ULinkList uLinkList = projectULinkList.getULinkList();
            ArrayList<UPosition> uPositions = projectULinkList.getUPositions();
            int positionIndex = uPositions.get(0).index();
            int remainingUtility = 0;

            for (int i = uLinkList.length() - 1; i >= positionIndex; --i) {
                int item = uLinkList.itemName(i);

                if (!isRemove[item]) {
                    uLinkList.setRemainUtility(i, remainingUtility);
                    remainingUtility += uLinkList.utility(i);
                } else {  // ??? can be delete 
                    // no, someone >= minUtility should reset remaining utility
                    uLinkList.setRemainUtility(i, remainingUtility);
                }
            }
        }
        DBUpdated = false;
    }

    @Override
    public String toString() {
        return "HuspMiner{" +
                "threshold= " + threshold +
                ", DB= '" + pathname.split("/")[pathname.split("/").length - 1] +
                ", minUtility= " + minUtility +
                ", huspNum= " + huspNum +
                ", candidateNum= " + candidateNum +
                '}';
    }


    public ArrayList<String> getResults() {
        ArrayList<String> ret = new ArrayList<String>();
        ret.add("HuspMiner");
        ret.add("" + threshold);
        ret.add("" + huspNum);
        ret.add("" + candidateNum);
        return ret;
    }

    /**
     * Print statistics about the algorithm execution
     */
    public void printStatistics()  {
        //System.out.println("=============  HUSPull_PLUS ALGORITHM - STATS ============");
        //System.out.println(" Total utility of DB: " + databaseUtility);
        //System.out.println("k = " + k);
        System.out.println("Execution time = " + (System.currentTimeMillis() - currentTime)/1000.0 + " s");
        System.out.println("Max memory = " + MemoryLogger.getInstance().getMaxMemory() + "  MB");
        //System.out.println("HUSPs: " + huspNum);
        System.out.println("Candidates generated = " + candidateNum+" + "+candidateNum2 + " = "+ (candidateNum+candidateNum2));
    }

    private void mirrorPatternsToOutput(Path sourcePath) throws IOException {
        if (output == null || output.isBlank()) {
            return;
        }
        Path targetPath = Path.of(output).toAbsolutePath();
        Path parent = targetPath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.copy(sourcePath, targetPath, StandardCopyOption.REPLACE_EXISTING);
    }

    public Path getLastPatternsFilePath() {
        return lastPatternsFilePath;
    }

    public double getLastRuntimeSeconds() {
        return lastRuntimeSeconds;
    }

    public double getLastMaxMemoryMb() {
        return lastMaxMemoryMb;
    }

    public long getLastCandidateCount() {
        return lastCandidateCount;
    }

    private void tryAddToTopK(List<Integer> pattern, int utility, ArrayList<HUSPPattern> patList) {
        if (pattern == null || pattern.isEmpty()) {
            return;
        }
        if (!isValidPattern(pattern)) {
            //System.out.println("invalid pattern");
            return;
        }

        String key = pattern.toString();
        //if (seenPatterns.contains(key)) return;  // already added

        HUSPPattern newPattern = new HUSPPattern(pattern, utility);
        if (utility > minUtility) {
            patList.set(k - 1, newPattern);
            patList.sort((a, b) -> Integer.compare(b.utility, a.utility));
            if (minUtility < patList.get(k - 1).utility) minUtility = patList.get(k - 1).utility;
        }
    }

    private boolean isValidPattern(List<Integer> pattern) {
        if (pattern == null || pattern.isEmpty()) {
            //System.out.println("pattern is null or empty");
            return false;
        }

        boolean inItemset = false;
        for (int i = 0; i < pattern.size(); i++) {
            int val = pattern.get(i);
            if (val == -1) {
                if (!inItemset) {
                    //System.out.println("invalid: starts with -1 or two -1s in a row");
                    return false; // invalid: starts with -1 or two -1s in a row
                }
                inItemset = false;
                //System.out.println("val == -1");
            } else {
                inItemset = true;
            }
        }
        return inItemset; // must end in a proper itemset
    }

    private void initializeTopKList(HashMap<Integer, Integer> mapItemToSWU) {
        
        double time1 = System.currentTimeMillis();

        switch (initStrategy) {
            case 1:
                System.out.println("Executing fastInitTopK...");
                algoName += "1";
                fastInitTopK(mapItemToSWU);
                break;
            case 2:
                System.out.println("Executing initWith2Items...");
                algoName += "2";
                initWith2Items(mapItemToSWU);
                break;
            case 3:
                System.out.println("Executing buildInitialTopK...");
                algoName += "3";
                buildInitialTopK(mapItemToSWU);
                prefix.clear();
                break;
            case 4:
                System.out.println("Executing buildInitialTopKwithGA...");
                algoName += "4";
                buildInitialTopKwithGA(mapItemToSWU);
                break;
            case 0:
                System.out.println("No method executed.");
                algoName += "0";
                break;
            default:
                System.out.println("Invalid choice.");
                break;
        }
        initialTKList.clear();
        double time2 = System.currentTimeMillis();
        System.out.println("initialization minUtility = "+minUtility);
        System.out.println("initialization time = "+((time2-time1)/1000));
        System.out.println("initialization candidates generated = "+candidateNum2);
    }









private void buildInitialTopKwithGA(HashMap<Integer, Integer> mapItemToSWU) {
    // Get top m q-sequences and convert to HUSPPattern



    List<ULinkList> topMqSeqsULink = getTopMSequencesByUtility(m);
    List<HUSPPattern> topMqSeqs = convertULinkListToHUSPPatterns(topMqSeqsULink);
    
    // Get top m 1&2 item patterns as HUSPPattern
    List<HUSPPattern> topM12patterns = getTop12ItemPatterns(mapItemToSWU, k);
    
    // Merge both lists and get final top-k
    List<HUSPPattern> topMSeqs = merge(topMqSeqs, topM12patterns);
    
    // Add to initial top-k list
    for (HUSPPattern huspPattern : topMSeqs) {
        tryAddToTopK(huspPattern.sequence, huspPattern.utility, initialTKList);
    }
    //System.out.println("initialTKList.size()="+initialTKList.size());
    
    // Add diverse random patterns
    addRandomPatterns(mapItemToSWU, k);
    //System.out.println("initialTKList.size()="+initialTKList.size());
    
    // Remove duplicates and recalculate utilities
    //removeDuplicatesAndRecalculate();
    //System.out.println("initialTKList.size()="+initialTKList.size());
    
    int generation = 0;
    int maxGenerations = 100;
    int stagnationCount = 0;
    int maxStagnation = 10;
    int prevBestUtility = getBestUtility();
    long startTime = System.currentTimeMillis();
    int maxSeconds = 30; // 30 second limit
    int maxMilliseconds = maxSeconds * 1000;
    
    // Genetic algorithm parameters
    double mutationRate = 0.5;
    /*Probability that each gene in an offspring gets randomly changed
    
    Higher values (0.8-0.95):
    More exploration, genetic diversity
    Helps escape local optima
    Can disrupt good solutions too much
    Slower convergence

    Lower values (0.01-0.3):
    More exploitation of current solutions
    Faster convergence
    Risk of getting stuck in local optima
    Less genetic diversity
    Typical range: 0.01 to 0.3 (1% to 30%)
    */
    double crossoverRate = 0.6;
    /*Probability that two parents will produce offspring through crossover
    Higher values (0.8-0.95):
    More recombination of good traits
    Better exploitation of current population
    Standard approach for most problems

    Lower values (0.3-0.6):

    Less mixing of solutions
    More reliance on mutation for diversity
    Can slow down convergence
    Typical range: 0.6 to 0.9 (60% to 90%)
    */
    double eliteRatio = 0.1; // Keep only top 10%
    /*Percentage of best individuals automatically kept for next generation
    Higher values (0.2-0.5):

    Preserves more good solutions
    Faster convergence
    Risk of premature convergence
    Less diversity

    Lower values (0.05-0.15):

    More diversity in population
    Slower convergence
    Better exploration
    Risk of losing good solutions

    Typical range: 0.05 to 0.2 (5% to 20%)
    */
    //System.out.println("Starting GA with " + initialTKList.size() + " initial patterns");
    
    while (generation < maxGenerations && stagnationCount < maxStagnation) {
        long currentTime = System.currentTimeMillis();
        long elapsed = currentTime - startTime;
        
        // Check time limit at the beginning of each generation
        if (elapsed >= maxMilliseconds) {
            System.out.println("Time limit of " + maxSeconds + " seconds reached after " + generation + " generations");
            break;
        }

        List<HUSPPattern> currentPopulation = new ArrayList<>(initialTKList);
        List<HUSPPattern> newGeneration = new ArrayList<>();
        
        // Sort by utility (descending)
        currentPopulation.sort((a, b) -> Integer.compare(b.utility, a.utility));
        
        // Keep elite individuals (but avoid duplicates)
        int eliteSize = Math.max(1, (int) (currentPopulation.size() * eliteRatio));
        Set<String> addedPatterns = new HashSet<>();
        
        for (HUSPPattern pattern : currentPopulation) {
            if (newGeneration.size() >= eliteSize) break;
            String patternStr = pattern.sequence.toString();
            if (!addedPatterns.contains(patternStr)) {
                newGeneration.add(new HUSPPattern(new ArrayList<>(pattern.sequence), pattern.utility));
                addedPatterns.add(patternStr);
            }
        }
        
        // Generate offspring through crossover and mutation
        int attempts = 0;
        int maxAttempts = k * 10; // Prevent infinite loops
        
        while (newGeneration.size() < k * 2 && attempts < maxAttempts) {
            attempts++;
            
            // Check time limit during offspring generation
            currentTime = System.currentTimeMillis();
            elapsed = currentTime - startTime;
            if (elapsed >= maxMilliseconds) {
                System.out.println("Time limit of " + maxSeconds + " seconds reached after " + generation + " generations");
                return; // Exit immediately from the method
            }
            
            HUSPPattern parent1 = tournamentSelection(currentPopulation, 3);
            HUSPPattern parent2 = tournamentSelection(currentPopulation, 3);
            
            List<HUSPPattern> offspring = new ArrayList<>();
            
            // Crossover
            if (Math.random() < crossoverRate) {
                offspring.addAll(crossover(parent1, parent2, mapItemToSWU));
            } else {
                offspring.add(parent1);
                offspring.add(parent2);
            }
            
            // Mutate offspring
            for (HUSPPattern child : offspring) {
                // Check time limit during mutation
                currentTime = System.currentTimeMillis();
                elapsed = currentTime - startTime;
                if (elapsed >= maxMilliseconds) {
                    System.out.println("Time limit of " + maxSeconds + " seconds reached after " + generation + " generations");
                    return; // Exit immediately from the method
                }
                
                if (Math.random() < mutationRate) {
                    HUSPPattern mutated = mutate(child, mapItemToSWU);
                    if (mutated != null) {
                        child = mutated;
                    }
                }
                
                if (isValidPattern2(child.sequence)) {
                    String childStr = child.sequence.toString();
                    if (!addedPatterns.contains(childStr)) {
                        child.utility = computePatternUtility(child.sequence); // Use actual utility
                        newGeneration.add(child);
                        addedPatterns.add(childStr);
                    }
                }
            }
        }
        
        // Add some random patterns to maintain diversity
        if (generation % 10 == 0) {
            addRandomPatternsToGeneration(newGeneration, addedPatterns, mapItemToSWU, k / 4);
        }
        
        // Select best k patterns
        for (HUSPPattern p : newGeneration){
            tryAddToTopK(p.sequence, p.utility, initialTKList);
        }
        
        // Check for improvement
        int currentBestUtility = getBestUtility();
        if (currentBestUtility > prevBestUtility) {
            stagnationCount = 0;
            prevBestUtility = currentBestUtility;
        } else {
            stagnationCount++;
        }
        
        // Calculate diversity
        double diversity = calculatePopulationDiversity();
        
        // If diversity is too low, inject random patterns
        if (diversity < 0.3 && generation % 5 == 0) {
            System.out.println("Low diversity detected, injecting random patterns");
            injectDiversityToPopulation(mapItemToSWU);
        }
        
        generation++; // Don't forget to increment generation counter
    }
}


// Method to generate top-k 1&2 item patterns as HUSPPattern
private ArrayList<HUSPPattern> getTop12ItemPatterns(HashMap<Integer, Integer> mapItemToSWU, int k) {
    double startTime1 = System.currentTimeMillis();
    // Sort items by decreasing SWU
    List<Integer> sortedItems = mapItemToSWU.keySet().stream()
        .sorted((a, b) -> Integer.compare(mapItemToSWU.get(b), mapItemToSWU.get(a)))
        .collect(java.util.stream.Collectors.toList());

    ArrayList<HUSPPattern> candidatePatterns = new ArrayList<>();
    for (int i = 0; i < k; i++) {
        candidatePatterns.add(new HUSPPattern(new ArrayList<>(List.of(-1)), 0));
    }

    // === 1-ITEM PATTERNS ===
    //System.out.println("Generating 1-item patterns");
    int counting = 0;
    int itemCount = 0;
    int globalConcats = 0;
    double startT1 = System.currentTimeMillis();
    for (Map.Entry<Integer, Integer> entry : mapItemToSWU.entrySet()) {
        if (entry.getValue() >= minUtility) {
            candidateNum += 1;
            int addItem = entry.getKey();
            int sumUtility = 0;
            int upperBound = 0;
            ArrayList<ProjectULinkList> newProjectULinkListDB = new ArrayList<ProjectULinkList>();

            for (ULinkList uLinkList : uLinkListDB) {
                Integer[] itemIndices = uLinkList.getItemIndices(addItem);
                if (itemIndices == null)
                    continue;
                // addItem should be in the transaction
                int utilityInTXN = 0;
                int ubInTXN = 0;
                ArrayList<UPosition> newUPositions = new ArrayList<UPosition>();

                for (int index : itemIndices) {
                    int curUtility = uLinkList.utility(index);
                    utilityInTXN = Math.max(utilityInTXN, curUtility);
                    ubInTXN = Math.max(ubInTXN, getUpperBound(uLinkList, index, curUtility));
                    newUPositions.add(new UPosition(index, curUtility));
                }

                // update the sumUtility and upper-bound
                if (newUPositions.size() > 0) {
                    newProjectULinkListDB.add(
                            new ProjectULinkList(uLinkList, newUPositions, utilityInTXN));
                    sumUtility += utilityInTXN;
                    upperBound += ubInTXN;
                }

            }
            //System.out.println("item:"+addItem+", PEU="+upperBound);

            // upperBound >= minUtility
            //System.out.println("utility="+sumUtility);
            if (sumUtility >= minUtility) {
                tryAddToTopK(Arrays.asList(addItem), sumUtility, candidatePatterns);
            }
            int q = mapItemToSWU.size() / 2;
            int l = Math.max(1, (6 * k) / Math.max(q, 1));
            //System.out.println("l = "+l);
            int totalConcats = 0;

            if (upperBound >= minUtility) {
                for (Map.Entry<Integer, Integer> entr : mapItemToSWU.entrySet()) {
                
                if (totalConcats >= l || globalConcats >= k*2) {
                    //System.out.println("totalConcats="+totalConcats);
                    break;
                }

                int nxtItem = entr.getKey();
                int swu = entr.getValue();

                if (swu < minUtility) {
                    totalConcats--;
                    globalConcats--;
                    continue;
                }

                // ====== I-CONCATENATION ======
                int sumUtilityI = 0;
                ArrayList<ProjectULinkList> dbI = new ArrayList<>();

                for (ProjectULinkList projectULinkList : newProjectULinkListDB) {
                    ULinkList uLinkList = projectULinkList.getULinkList();
                    ArrayList<UPosition> uPositions = projectULinkList.getUPositions();
                    Integer[] itemIndices = uLinkList.getItemIndices(nxtItem);
                    if (itemIndices == null) continue;

                    int utilTXN = 0;
                    ArrayList<UPosition> newUPositions = new ArrayList<>();

                    for (int i = 0, j = 0; i < uPositions.size() && j < itemIndices.length;) {
                        int pAdd = itemIndices[j];
                        int pBase = uPositions.get(i).index();

                        int set1 = uLinkList.whichItemset(pBase);
                        int set2 = uLinkList.whichItemset(pAdd);

                        if (set1 == set2) {
                            int curUtil = uLinkList.utility(pAdd) + uPositions.get(i).utility();
                            utilTXN = Math.max(utilTXN, curUtil);
                            newUPositions.add(new UPosition(pAdd, curUtil));
                            i++; j++;
                        } else if (set1 < set2) {
                            i++;
                        } else {
                            j++;
                        }
                    }

                    if (!newUPositions.isEmpty()) {
                        dbI.add(new ProjectULinkList(uLinkList, newUPositions, utilTXN));
                        sumUtilityI += utilTXN;
                    }
                }

                if (sumUtilityI >= minUtility) {
                    tryAddToTopK(Arrays.asList(nxtItem), sumUtilityI, candidatePatterns);
                }

                // ====== S-CONCATENATION ======
                int sumUtilityS = 0;
                ArrayList<ProjectULinkList> dbS = new ArrayList<>();

                for (ProjectULinkList projectULinkList : newProjectULinkListDB) {
                    ULinkList uLinkList = projectULinkList.getULinkList();
                    ArrayList<UPosition> uPositions = projectULinkList.getUPositions();
                    Integer[] itemIndices = uLinkList.getItemIndices(nxtItem);
                    if (itemIndices == null) continue;

                    int utilTXN = 0;
                    ArrayList<UPosition> newUPositions = new ArrayList<>();
                    int maxPrefixUtil = 0;

                    for (int i = 0, j = 0; j < itemIndices.length; j++) {
                        int pAdd = itemIndices[j];
                        for (; i < uPositions.size(); i++) {
                            int nextItemset = uLinkList.nextItemsetPos(uPositions.get(i).index());
                            if (nextItemset != -1 && nextItemset <= pAdd) {
                                maxPrefixUtil = Math.max(maxPrefixUtil, uPositions.get(i).utility());
                            } else {
                                break;
                            }
                        }

                        if (maxPrefixUtil > 0) {
                            int curUtil = uLinkList.utility(pAdd) + maxPrefixUtil;
                            newUPositions.add(new UPosition(pAdd, curUtil));
                            utilTXN = Math.max(utilTXN, curUtil);
                        }
                    }

                    if (!newUPositions.isEmpty()) {
                        dbS.add(new ProjectULinkList(uLinkList, newUPositions, utilTXN));
                        sumUtilityS += utilTXN;
                    }
                }

                if (sumUtilityS >= minUtility) {
                    tryAddToTopK(Arrays.asList(-1, nxtItem), sumUtilityS, candidatePatterns);
                }
                totalConcats++;
                }
            }   

            if (globalConcats >= k*2) {
                //System.out.println("totalConcats="+totalConcats);
                break;
            }
        }
    }
    System.out.println("building 1&2 length patterns in "+((System.currentTimeMillis()-startT1)/1000)+"seconds");

    System.out.println("Total candidatePatterns = " + candidatePatterns.size());

    return candidatePatterns.stream()
        .sorted((a, b) -> Integer.compare(b.utility, a.utility))
        .limit(k)
        .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
}


// Helper method to convert ULinkList to HUSPPattern
private List<HUSPPattern> convertULinkListToHUSPPatterns(List<ULinkList> uLinkLists) {
    List<HUSPPattern> huspPatterns = new ArrayList<>();
    
    for (ULinkList uList : uLinkLists) {
        // Convert ULinkList to pattern format
        ArrayList<Integer> pattern = sequenceToPattern(uList);
        
        // Calculate utility by summing utilities of all items in the pattern
        int totalUtility = calculatePatternUtilityFromULinkList(uList, pattern);
        
        huspPatterns.add(new HUSPPattern(pattern, totalUtility));
    }
    
    return huspPatterns;
}

// Helper method to calculate pattern utility from ULinkList
private int calculatePatternUtilityFromULinkList(ULinkList uList, ArrayList<Integer> pattern) {
    int totalUtility = 0;
    
    for (Integer item : pattern) {
        if (item != -1) { // Skip separator
            // Get all indices of this item and sum their utilities
            Integer[] indices = uList.getItemIndices(item);
            for (int i = 0; i < indices.length; i++) {
                int index = indices[i];
                totalUtility += uList.utility(index);
            }

        }
    }
    
    return totalUtility;
}

// Method to merge two HUSPPattern lists and get top-k by utility
private List<HUSPPattern> merge(List<HUSPPattern> list1, List<HUSPPattern> list2) {
    List<HUSPPattern> combined = new ArrayList<>();
    combined.addAll(list1);
    combined.addAll(list2);
    
    // Sort by utility (descending) and take top k
    return combined.stream()
        .sorted((a, b) -> Integer.compare(b.utility, a.utility))
        .limit(k)
        .collect(Collectors.toList());
}






private void removeDuplicatesAndRecalculate() {
    Set<String> seen = new HashSet<>();
    ArrayList<HUSPPattern> unique = new ArrayList<>();
    
    for (HUSPPattern pattern : initialTKList) {
        String patternStr = pattern.sequence.toString();
        if (!seen.contains(patternStr)) {
            pattern.utility = computePatternUtility(pattern.sequence); // Recalculate with actual function
            unique.add(pattern);
            seen.add(patternStr);
        }
    }
    
    initialTKList = unique;
}

private int getBestUtility() {
    return initialTKList.isEmpty() ? 0 : 
           initialTKList.stream().mapToInt(p -> p.utility).max().orElse(0);
}

private double calculatePopulationDiversity() {
    if (initialTKList.size() <= 1) return 0.0;
    
    Set<String> uniquePatterns = new HashSet<>();
    for (HUSPPattern pattern : initialTKList) {
        uniquePatterns.add(pattern.sequence.toString());
    }
    
    return (double) uniquePatterns.size() / initialTKList.size();
}

private void injectDiversityToPopulation(HashMap<Integer, Integer> mapItemToSWU) {
    int diversityInjection = Math.min(k / 3, 10);
    
    // Remove some worst performers
    initialTKList.sort((a, b) -> Integer.compare(b.utility, a.utility));
    if (initialTKList.size() > diversityInjection) {
        initialTKList = new ArrayList<>(initialTKList.subList(0, initialTKList.size() - diversityInjection));
    }
    
    // Add random patterns
    addRandomPatterns(mapItemToSWU, diversityInjection);
}

private void addRandomPatternsToGeneration(List<HUSPPattern> generation, Set<String> addedPatterns, 
                                         HashMap<Integer, Integer> mapItemToSWU, int count) {
    List<Integer> highUtilityItems = mapItemToSWU.entrySet().stream()
        .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
        .limit(15)
        .map(Map.Entry::getKey)
        .collect(Collectors.toList());
    
    Random rand = new Random();
    int attempts = 0;
    int added = 0;
    
    while (added < count && attempts < count * 5) {
        attempts++;
        ArrayList<Integer> pattern = new ArrayList<>();
        int patternLength = rand.nextInt(4) + 1; // Length 1-4
        
        for (int j = 0; j < patternLength; j++) {
            if (j > 0 && rand.nextDouble() < 0.2) { // 20% chance to add separator
                pattern.add(-1);
            }
            pattern.add(highUtilityItems.get(rand.nextInt(Math.min(highUtilityItems.size(), 10))));
        }
        
        pattern = cleanPattern(pattern);
        String patternStr = pattern.toString();
        
        if (isValidPattern2(pattern) && !addedPatterns.contains(patternStr)) {
            int utility = computePatternUtility(pattern); // Use actual utility
            generation.add(new HUSPPattern(pattern, utility));
            addedPatterns.add(patternStr);
            added++;
        }
    }
}

private void addRandomPatterns(HashMap<Integer, Integer> mapItemToSWU, int count) {
    List<Integer> highUtilityItems = mapItemToSWU.entrySet().stream()
        .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
        .limit(20)
        .map(Map.Entry::getKey)
        .collect(Collectors.toList());
    
    Random rand = new Random();
    Set<String> existingPatterns = initialTKList.stream()
        .map(p -> p.sequence.toString())
        .collect(Collectors.toSet());
    
    int attempts = 0;
    int added = 0;
    
    while (added < count && attempts < count * 3) {
        attempts++;
        ArrayList<Integer> pattern = new ArrayList<>();
        int patternLength = rand.nextInt(3) + 1; // Length 1-3
        
        for (int j = 0; j < patternLength; j++) {
            if (j > 0 && rand.nextDouble() < 0.25) { // 25% chance to add separator
                pattern.add(-1);
            }
            pattern.add(highUtilityItems.get(rand.nextInt(Math.min(highUtilityItems.size(), 8))));
        }
        
        pattern = cleanPattern(pattern);
        String patternStr = pattern.toString();
        
        if (isValidPattern2(pattern) && !existingPatterns.contains(patternStr)) {
            int utility = computePatternUtility(pattern); // Use actual utility
            initialTKList.add(new HUSPPattern(pattern, utility));
            existingPatterns.add(patternStr);
            added++;
        }
    }
}

private HUSPPattern tournamentSelection(List<HUSPPattern> population, int tournamentSize) {
    Random rand = new Random();
    HUSPPattern best = null;
    
    for (int i = 0; i < tournamentSize; i++) {
        HUSPPattern candidate = population.get(rand.nextInt(population.size()));
        if (best == null || candidate.utility > best.utility) {
            best = candidate;
        }
    }
    return best;
}

private List<HUSPPattern> crossover(HUSPPattern parent1, HUSPPattern parent2, HashMap<Integer, Integer> mapItemToSWU) {
    List<HUSPPattern> offspring = new ArrayList<>();
    
    List<Integer> seq1 = parent1.sequence;
    List<Integer> seq2 = parent2.sequence;
    
    // If sequences are too short, just return parents
    if (seq1.size() <= 1 || seq2.size() <= 1) {
        return Arrays.asList(
            new HUSPPattern(new ArrayList<>(seq1), parent1.utility),
            new HUSPPattern(new ArrayList<>(seq2), parent2.utility)
        );
    }
    
    Random rand = new Random();
    
    // Try different crossover strategies
    if (rand.nextDouble() < 0.5) {
        // Single-point crossover
        offspring.addAll(singlePointCrossover(seq1, seq2));
    } else {
        // Uniform crossover - combine items from both parents
        offspring.addAll(uniformCrossover(seq1, seq2, mapItemToSWU));
    }
    
    return offspring;
}

private List<HUSPPattern> singlePointCrossover(List<Integer> seq1, List<Integer> seq2) {
    Random rand = new Random();
    List<HUSPPattern> offspring = new ArrayList<>();
    
    int crossPoint1 = rand.nextInt(seq1.size());
    int crossPoint2 = rand.nextInt(seq2.size());
    
    ArrayList<Integer> child1 = new ArrayList<>();
    ArrayList<Integer> child2 = new ArrayList<>();
    
    child1.addAll(seq1.subList(0, crossPoint1));
    child1.addAll(seq2.subList(crossPoint2, seq2.size()));
    
    child2.addAll(seq2.subList(0, crossPoint2));
    child2.addAll(seq1.subList(crossPoint1, seq1.size()));
    
    child1 = cleanPattern(child1);
    child2 = cleanPattern(child2);
    
    if (isValidPattern2(child1)) {
        offspring.add(new HUSPPattern(child1, 0));
    }
    if (isValidPattern2(child2)) {
        offspring.add(new HUSPPattern(child2, 0));
    }
    
    return offspring;
}

private List<HUSPPattern> uniformCrossover(List<Integer> seq1, List<Integer> seq2, HashMap<Integer, Integer> mapItemToSWU) {
    List<HUSPPattern> offspring = new ArrayList<>();
    Random rand = new Random();
    
    // Extract unique items from both parents
    Set<Integer> items1 = seq1.stream().filter(x -> x != -1).collect(Collectors.toSet());
    Set<Integer> items2 = seq2.stream().filter(x -> x != -1).collect(Collectors.toSet());
    
    // Create combinations
    Set<Integer> combinedItems = new HashSet<>(items1);
    combinedItems.addAll(items2);
    
    if (combinedItems.size() > 1) {
        List<Integer> itemsList = new ArrayList<>(combinedItems);
        
        // Create two different combinations
        ArrayList<Integer> child1 = new ArrayList<>();
        ArrayList<Integer> child2 = new ArrayList<>();
        
        // Randomly select items for each child
        for (Integer item : itemsList) {
            if (rand.nextDouble() < 0.7) { // 70% chance to include item
                child1.add(item);
            }
            if (rand.nextDouble() < 0.7) {
                child2.add(item);
            }
        }
        
        // Ensure children are not empty
        if (child1.isEmpty() && !itemsList.isEmpty()) {
            child1.add(itemsList.get(0));
        }
        if (child2.isEmpty() && !itemsList.isEmpty()) {
            child2.add(itemsList.get(rand.nextInt(itemsList.size())));
        }
        
        if (isValidPattern2(child1)) {
            offspring.add(new HUSPPattern(child1, 0));
        }
        if (isValidPattern2(child2)) {
            offspring.add(new HUSPPattern(child2, 0));
        }
    }
    
    return offspring;
}

private HUSPPattern mutate(HUSPPattern pattern, HashMap<Integer, Integer> mapItemToSWU) {
    ArrayList<Integer> mutated = new ArrayList<>(pattern.sequence);
    Random rand = new Random();
    
    if (mutated.isEmpty()) return null;
    
    double mutationType = rand.nextDouble();
    
    if (mutationType < 0.3 && mutated.size() > 1) {
        // Deletion mutation (30% chance, only if pattern has >1 elements)
        List<Integer> nonSeparatorPos = new ArrayList<>();
        for (int i = 0; i < mutated.size(); i++) {
            if (mutated.get(i) != -1) nonSeparatorPos.add(i);
        }
        if (!nonSeparatorPos.isEmpty()) {
            int pos = nonSeparatorPos.get(rand.nextInt(nonSeparatorPos.size()));
            mutated.remove(pos);
        }
    } else if (mutationType < 0.65) {
        // Addition mutation (35% chance)
        List<Integer> candidateItems = mapItemToSWU.entrySet().stream()
            .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
            .limit(12)
            .map(Map.Entry::getKey)
            .collect(Collectors.toList());
        
        if (!candidateItems.isEmpty()) {
            int pos = rand.nextInt(mutated.size() + 1);
            int newItem = candidateItems.get(rand.nextInt(candidateItems.size()));
            
            // Don't add if item already exists in pattern
            if (!mutated.contains(newItem)) {
                if (pos > 0 && mutated.get(pos - 1) != -1 && rand.nextDouble() < 0.2) {
                    mutated.add(pos, -1);
                    pos++;
                }
                mutated.add(pos, newItem);
            }
        }
    } else {
        // Substitution mutation (35% chance)
        List<Integer> nonSeparatorPositions = new ArrayList<>();
        for (int i = 0; i < mutated.size(); i++) {
            if (mutated.get(i) != -1) {
                nonSeparatorPositions.add(i);
            }
        }
        
        if (!nonSeparatorPositions.isEmpty()) {
            List<Integer> candidateItems = mapItemToSWU.entrySet().stream()
                .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
                .limit(15)
                .map(Map.Entry::getKey)
                .collect(Collectors.toList());
            
            if (!candidateItems.isEmpty()) {
                int pos = nonSeparatorPositions.get(rand.nextInt(nonSeparatorPositions.size()));
                int newItem = candidateItems.get(rand.nextInt(candidateItems.size()));
                
                // Only substitute if the new item is not already in the pattern
                if (!mutated.contains(newItem)) {
                    mutated.set(pos, newItem);
                }
            }
        }
    }
    
    mutated = cleanPattern(mutated);
    
    if (isValidPattern2(mutated)) {
        return new HUSPPattern(mutated, 0);
    }
    return pattern; // Return original if mutation failed
}

private ArrayList<Integer> cleanPattern(ArrayList<Integer> pattern) {
    ArrayList<Integer> cleaned = new ArrayList<>();
    
    for (int i = 0; i < pattern.size(); i++) {
        int item = pattern.get(i);
        
        // Skip consecutive separators
        if (item == -1) {
            if (cleaned.isEmpty() || cleaned.get(cleaned.size() - 1) != -1) {
                cleaned.add(item);
            }
        } else {
            cleaned.add(item);
        }
    }
    
    // Remove trailing separator
    if (!cleaned.isEmpty() && cleaned.get(cleaned.size() - 1) == -1) {
        cleaned.remove(cleaned.size() - 1);
    }
    
    // Remove leading separator
    if (!cleaned.isEmpty() && cleaned.get(0) == -1) {
        cleaned.remove(0);
    }
    
    return cleaned;
}

// Using existing isValidPattern2 method from the class

private boolean isValidPattern2(List<Integer> pattern) {
    if (pattern == null || pattern.isEmpty()) return false;
    
    // Check for valid structure
    boolean hasNonSeparator = false;
    for (int item : pattern) {
        if (item != -1) {
            hasNonSeparator = true;
            break;
        }
    }
    
    return hasNonSeparator;
}




    private List<ULinkList> getTopMSequencesByUtility(int m) {
        return Arrays.stream(uLinkListDB)
            .sorted((a, b) -> Integer.compare(getSequenceUtility(b), getSequenceUtility(a)))
            .limit(m)
            .toList();
    }

    private int getSequenceUtility(ULinkList uList) {
        return uList.utility(0) + uList.remainUtility(0);
    }

    private HashMap<Integer, Integer> getTopSWUItems(HashMap<Integer, Integer> mapItemToSWU, double percent) {
        int limit = (int) (mapItemToSWU.size() * percent);

        return mapItemToSWU.entrySet().stream()
            .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
            .limit(limit)
            .collect(Collectors.toMap(
                Map.Entry::getKey,
                Map.Entry::getValue,
                (e1, e2) -> e1,
                HashMap::new
            ));
    }

    private ArrayList<Integer> sequenceToPattern(ULinkList uList) {
        ArrayList<Integer> pattern = new ArrayList<>();
        int lastSet = -2;

        for (int i = 0; i < uList.length(); i++) {
            int set = uList.whichItemset(i);
            if (set != lastSet && lastSet != -2) pattern.add(-1);
            pattern.add(uList.itemName(i));
            lastSet = set;
        }

        return pattern;
    }

    private List<HUSPPattern> mutateGeneration(List<HUSPPattern> currentGen, HashMap<Integer, Integer> swuMap) {
        List<HUSPPattern> children = new ArrayList<>();
        System.out.println("calling mutation algorithm");
        for (HUSPPattern parent : currentGen) {
            List<Integer> seq = parent.sequence;

            for (int i = 0; i < seq.size(); i++) {
                int item = seq.get(i);
                if (item == -1 || !swuMap.containsKey(item)) continue;

                ArrayList<Integer> mutated = new ArrayList<>(seq);
                mutated.remove(i);

                if (!isValidPattern(mutated)) continue;

                int utility = estimatePatternUtility(mutated);
                children.add(new HUSPPattern(mutated, utility));
            }
        }
        System.out.println("children : "+children);
        return children;
    }

    private int estimatePatternUtility(List<Integer> pattern) {
        int total = 0;

        for (ULinkList uList : uLinkListDB) {
            if (matchesPattern(uList, pattern)) {
                total += getSequenceUtility(uList);  // quick heuristic
            }
        }

        return total;
    }

    private boolean matchesPattern(ULinkList uList, List<Integer> pattern) {
        int pos = 0;
        for (int i = 0; i < uList.length() && pos < pattern.size(); i++) {
            int currentItem = uList.itemName(i);
            if (pattern.get(pos) == -1) {
                pos++;
                continue;
            }
            if (currentItem == pattern.get(pos)) pos++;
        }
        return pos == pattern.size();
    }

    private void fastInitTopK(HashMap<Integer, Integer> mapItemToSWU) {
        fastInitWithItems(mapItemToSWU);
        fastInitWithQSequences();
    }
    private void fastInitWithItems(HashMap<Integer, Integer> mapItemToSWU) {
        for (Map.Entry<Integer, Integer> entry : mapItemToSWU.entrySet()) {
            int item1 = entry.getKey();  // Get the item ID (key)
            int swu = entry.getValue();  // Get the SWU (value)

            // If SWU of item1 is less than current minUtility, skip it
            if (swu < minUtility) continue;

            int utility1 = compute1ItemUtility(item1);
            candidateNum2 ++;

            if (utility1 >= minUtility) {
                ArrayList<Integer> pattern1 = new ArrayList<>();
                pattern1.add(item1);
                tryAddToTopK(pattern1, utility1, initialTKList);
            }
        }

    }

    private void initWith2Items(HashMap<Integer, Integer> mapItemToSWUSorted) {
        for (Map.Entry<Integer, Integer> entry : mapItemToSWUSorted.entrySet()){
            int addItem = entry.getKey();
            if (entry.getValue() < minUtility) break;

            ArrayList<Integer> newPat = new ArrayList<>();
            newPat.add(addItem);

            candidateNum2 ++;
            int sumUtility = 0;
            int upperBound = 0;
            ArrayList<ProjectULinkList> newProjectULinkListDB = new ArrayList<>();

            // Step 2: Build projected DB for 1-item pattern
            for (ULinkList uLinkList : uLinkListDB) {
                Integer[] itemIndices = uLinkList.getItemIndices(addItem);
                if (itemIndices == null) continue;

                int utilityInTXN = 0;
                int ubInTXN = 0;
                ArrayList<UPosition> newUPositions = new ArrayList<>();

                for (int index : itemIndices) {
                    int curUtility = uLinkList.utility(index);
                    utilityInTXN = Math.max(utilityInTXN, curUtility);
                    ubInTXN = Math.max(ubInTXN, getUpperBound(uLinkList, index, curUtility));
                    newUPositions.add(new UPosition(index, curUtility));
                }

                if (!newUPositions.isEmpty()) {
                    newProjectULinkListDB.add(new ProjectULinkList(uLinkList, newUPositions, utilityInTXN));
                    sumUtility += utilityInTXN;
                    upperBound += ubInTXN;
                }
            }

            if (sumUtility >= minUtility) {
                tryAddToTopK(newPat, sumUtility, initialTKList);
            }
            //System.out.println("newPat : "+newPat+", utility="+sumUtility);

            // Step 3: Try 2-item patterns only if promising
            if (upperBound < minUtility) continue;

            for (Map.Entry<Integer, Integer> entry2 : mapItemToSWUSorted.entrySet()) {
                int addItem2 = entry2.getKey();
                if (entry2.getValue() < minUtility) break;
                if (addItem2 <= addItem) continue;  // To avoid duplicates

                // === I-CONCAT ===
                ArrayList<Integer> iPat = new ArrayList<>(newPat);
                iPat.add(addItem2);
                int sumUtilI = 0;
                candidateNum2 ++;
                for (ProjectULinkList proj : newProjectULinkListDB) {
                    ULinkList ul = proj.getULinkList();
                    ArrayList<UPosition> positions = proj.getUPositions();
                    Integer[] indices = ul.getItemIndices(addItem2);
                    if (indices == null) continue;

                    for (int i = 0, j = 0; i < positions.size() && j < indices.length;) {
                        int pBase = positions.get(i).index();
                        int pAdd = indices[j];
                        int setBase = ul.whichItemset(pBase);
                        int setAdd = ul.whichItemset(pAdd);

                        if (setBase == setAdd) {
                            int util = ul.utility(pAdd) + positions.get(i).utility();
                            sumUtilI += util;
                            break;
                        } else if (setBase < setAdd) {
                            i++;
                        } else {
                            j++;
                        }
                    }
                }
                if (sumUtilI >= minUtility) {
                    tryAddToTopK(iPat, sumUtilI, initialTKList);
                }
                //System.out.println("iPat : "+iPat+", utility="+sumUtilI);

                // === S-CONCAT ===
                ArrayList<Integer> sPat = new ArrayList<>(newPat);
                sPat.add(-1);
                sPat.add(addItem2);
                int sumUtilS = 0;
                candidateNum2 ++;
                for (ProjectULinkList proj : newProjectULinkListDB) {
                    ULinkList ul = proj.getULinkList();
                    ArrayList<UPosition> positions = proj.getUPositions();
                    Integer[] indices = ul.getItemIndices(addItem2);
                    if (indices == null) continue;

                    int maxPrefixUtil = 0;
                    for (int i = 0, j = 0; j < indices.length; j++) {
                        int pAdd = indices[j];
                        for (; i < positions.size(); i++) {
                            int next = ul.nextItemsetPos(positions.get(i).index());
                            if (next != -1 && next <= pAdd) {
                                maxPrefixUtil = Math.max(maxPrefixUtil, positions.get(i).utility());
                            } else {
                                break;
                            }
                        }

                        if (maxPrefixUtil > 0) {
                            int util = ul.utility(pAdd) + maxPrefixUtil;
                            sumUtilS += util;
                            break;
                        }
                    }
                }
                if (sumUtilS >= minUtility) {
                    tryAddToTopK(sPat, sumUtilS, initialTKList);
                }
                //System.out.println("sPat : "+sPat+", utility="+sumUtilS);
            }
        }
    }

    private int compute1ItemUtility(int item) {
        int total = 0;
        for (ULinkList uList : uLinkListDB) {
            Integer[] positions = uList.getItemIndices(item);
            if (positions == null) continue;

            int max = 0;
            for (int pos : positions) {
                max = Math.max(max, uList.utility(pos));
            }
            total += max;
        }
        return total;
    }

    private void fastInitWithQSequences() {
        for (ULinkList uList : uLinkListDB) {
            int util = uList.utility(0) + uList.remainUtility(0);

            if (util >= minUtility) {
                candidateNum2 ++;
                ArrayList<Integer> pattern = new ArrayList<>();
                for (UItem item : uList.seq) {
                    pattern.add(item.itemName());  // includes -1 for itemset boundaries
                }

                if (!patternExistsInList(pattern, initialTKList)) {
                    tryAddToTopK(pattern, util, initialTKList);
                }
            }
        }
    }

    private boolean patternExistsInList(List<Integer> pattern, List<HUSPPattern> patternList) {
        for (HUSPPattern p : patternList) {
            if (p.sequence.equals(pattern)) {
                return true;
            }
        }
        return false;
    }

    private int computePatternUtility(List<Integer> pattern) {
        int totalUtility = 0;

        for (ULinkList uList : uLinkListDB) {
            List<Integer> seq = new ArrayList<>();
            for (int i = 0; i < uList.length(); i++) {
                seq.add(uList.itemName(i));
            }

            // Attempt to match the pattern within this sequence
            int patternIdx = 0;
            int seqIdx = 0;
            int utility = 0;
            boolean matched = true;
            boolean isNewItemset = false;

            while (patternIdx < pattern.size()) {
                int target = pattern.get(patternIdx);

                if (target == -1) {
                    isNewItemset = true;
                    patternIdx++;
                    continue;
                }

                boolean found = false;
                while (seqIdx < uList.length()) {
                    if (uList.itemName(seqIdx) == target) {
                        utility += uList.utility(seqIdx);
                        seqIdx++;
                        found = true;
                        break;
                    }
                    if (isNewItemset) break;
                    seqIdx++;
                }

                if (!found) {
                    matched = false;
                    break;
                }

                isNewItemset = false;
                patternIdx++;
            }

            if (matched) {
                totalUtility += utility;
            }
        }

        return totalUtility;
    }






    private void buildInitialTopK(HashMap<Integer, Integer> mapItemToSWU) {
        // Sort items by decreasing SWU (highest utility to lowest)
        initializeHeuristics();
        //List<Map.Entry<Integer, Integer>> sortedItems = new ArrayList<>(mapItemToSWU.entrySet());
        //sortedItems.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        
        // Initialize timing and stopping criteria
        long startTime = System.currentTimeMillis() / 1000;
        double run_time = computeInitialExplorationTime();
        initStartTime = System.currentTimeMillis();
        initMinTime = computeInitialExplorationTime();
        initial_utility_stop = computeEarlyStopThreshold();
        iterations=0;
        oldUtil=0;
        olderUtil=0;

        
        //System.out.println("initStartTime=" + initMinTime + "ms");
        //System.out.println("initial_utility_stop=" + initial_utility_stop);
        
        // Iterate through sorted items (highest to lowest utility)
        for (Map.Entry<Integer, Integer> entry : mapItemToSWU.entrySet()) {
            int item = entry.getKey();
            
            // Build projected DB for this item
            int sumUtility = 0;
            int upperBound = 0;
            candidateNum2 ++;
            ArrayList<ProjectULinkList> projectedDB = new ArrayList<>();
            
            for (ULinkList uLinkList : uLinkListDB) {
                Integer[] itemIndices = uLinkList.getItemIndices(item);
                if (itemIndices == null) continue;
                
                int utilityInTXN = 0;
                int ubInTXN = 0;
                ArrayList<UPosition> newUPositions = new ArrayList<>();
                
                for (int index : itemIndices) {
                    int curUtility = uLinkList.utility(index);
                    utilityInTXN = Math.max(utilityInTXN, curUtility);
                    ubInTXN = Math.max(ubInTXN, getUpperBound(uLinkList, index, curUtility));
                    newUPositions.add(new UPosition(index, curUtility));
                }
                
                if (!newUPositions.isEmpty()) {
                    projectedDB.add(new ProjectULinkList(uLinkList, newUPositions, utilityInTXN));
                    sumUtility += utilityInTXN;
                    upperBound += ubInTXN;
                }
            }
            
            // Create pattern and add to prefix
            ArrayList<Integer> pattern = new ArrayList<>();
            pattern.add(item);
            prefix.add(item);
            
            if (sumUtility > 0) {
                // Try to add this pattern to TopK
                tryAddToTopK(pattern, sumUtility, initialTKList);
                
                //System.out.println("exploring " + pattern + " , SWU=" + entry.getValue());
                
                // Explore this pattern further through iConcat and sConcat
                explorePattern(pattern, projectedDB, sumUtility);
            }
            
            // Early stopping based on reaching target utility threshold
            if (improvRate < MINIMPROV && minUtility >= initial_utility_stop && (initStartTime+initMinTime) < System.currentTimeMillis()) {
                break;
            }
            if (olderUtil == minUtility && minUtility > 0) {
                //System.out.println("breaking!");
                break;
            }
        }
    }

    private void explorePattern(ArrayList<Integer> pattern, ArrayList<ProjectULinkList> projectedDB, int parentUtility) {

        if (olderUtil == minUtility  && minUtility > 0) {
            //System.out.println("breaking!"); 
            return;
        }
        iterations ++;
        if (iterations % N_STAGNATION == 0) {
            olderUtil = oldUtil;
            oldUtil = minUtility;
        }
        // Early stopping check - only stop when we reach target utility
        if (improvRate < MINIMPROV && minUtility >= initial_utility_stop && (initStartTime+initMinTime) < System.currentTimeMillis()) {
            return;
        }
        candidateNum2 ++;
        
        try {
            // I-Concatenation: items in same itemset
            HashMap<Integer, LastId> mapItemIConcatenationSwu = getMapItemIConcatenationSwu(projectedDB);
            HashMap<Integer, LastId> sortedIMap = mapItemIConcatenationSwu.entrySet()
            .stream()
            .sorted((e1, e2) -> Integer.compare(e2.getValue().swu, e1.getValue().swu)) // Descending
            .collect(Collectors.toMap(
                Map.Entry::getKey,
                Map.Entry::getValue,
                (e1, e2) -> e1,
                LinkedHashMap::new
            ));

        iConcat(projectedDB, sortedIMap, parentUtility);

        } catch (IOException e) {
            e.printStackTrace();
        }
        
        try {
            // S-Concatenation: items in subsequent itemsets
            HashMap<Integer, LastId> mapItemSConcatenationSwu = getMapItemSConcatenationSwu(projectedDB);
            HashMap<Integer, LastId> sortedSMap = mapItemSConcatenationSwu.entrySet()
            .stream()
            .sorted((e1, e2) -> Integer.compare(e2.getValue().swu, e1.getValue().swu)) // Descending
            .collect(Collectors.toMap(
                Map.Entry::getKey,
                Map.Entry::getValue,
                (e1, e2) -> e1,
                LinkedHashMap::new
            ));

        sConcat(projectedDB, sortedSMap, parentUtility);

        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    protected void iConcat(ArrayList<ProjectULinkList> projectedDB, HashMap<Integer, LastId> mapItemIConcatenationSwu, int parentUtility) throws IOException {
        
        for (Map.Entry<Integer, LastId> entry : mapItemIConcatenationSwu.entrySet()) {
            // Early termination check - only when we reach target utility
            if (improvRate < MINIMPROV && minUtility >= initial_utility_stop && (initStartTime+initMinTime) < System.currentTimeMillis()) {
                break;
            }
            if (olderUtil == minUtility && minUtility > 0) {
                //System.out.println("breaking!");
                return;
            }
            
            // Check if promising (PEU >= minUtility)
            if (entry.getValue().swu >= minUtility) {
                candidateNum += 1;
                
                int addItem = entry.getKey();
                int sumUtility = 0;
                int upperBound = 0;
                ArrayList<ProjectULinkList> newProjectULinkListDB = new ArrayList<>();
                
                // Build projected DB for extended pattern
                for (ProjectULinkList projectULinkList : projectedDB) {
                    ULinkList uLinkList = projectULinkList.getULinkList();
                    ArrayList<UPosition> uPositions = projectULinkList.getUPositions();
                    
                    Integer[] itemIndices = uLinkList.getItemIndices(addItem);
                    if (itemIndices == null) continue;
                    
                    int utilityInTXN = 0;
                    int ubInTXN = 0;
                    ArrayList<UPosition> newUPositions = new ArrayList<>();
                    
                    // I-Concatenation: addItem should be in same itemset as last item
                    int addItemInd;
                    for (int i = 0, j = 0; i < uPositions.size() && j < itemIndices.length; ) {
                        addItemInd = itemIndices[j];
                        UPosition uPosition = uPositions.get(i);
                        int uPositionItemsetIndex = uLinkList.whichItemset(uPosition.index());
                        int addItemItemsetIndex = uLinkList.whichItemset(addItemInd);
                        
                        if (uPositionItemsetIndex == addItemItemsetIndex) {
                            int curUtility = uLinkList.utility(addItemInd) + uPosition.utility();
                            utilityInTXN = Math.max(utilityInTXN, curUtility);
                            ubInTXN = Math.max(ubInTXN, getUpperBound(uLinkList, addItemInd, curUtility));
                            newUPositions.add(new UPosition(addItemInd, curUtility));
                            i++;
                            j++;
                        } else if (uPositionItemsetIndex > addItemItemsetIndex) {
                            j++;
                        } else {
                            i++;
                        }
                    }
                    
                    if (newUPositions.size() > 0) {
                        newProjectULinkListDB.add(new ProjectULinkList(uLinkList, newUPositions, utilityInTXN));
                        sumUtility += utilityInTXN;
                        upperBound += ubInTXN;
                    }
                }
                
                // Create new pattern
                ArrayList<Integer> newHUSP = new ArrayList<>(prefix);
                newHUSP.add(addItem);

                tryAddToTopK(newHUSP, sumUtility, initialTKList);

                
                updateImprovRate(sumUtility, parentUtility);
                // Continue exploring if child utility >= parent utility
                if (sumUtility >= parentUtility) {
                    prefix.add(addItem);
                    explorePattern(prefix, newProjectULinkListDB, sumUtility); 
                    prefix.remove(prefix.size() - 1);
                }
                // If child utility < parent utility, we drop it (don't dive further)
            }
            else break;
            
            // Update improvement rate periodically
            //if (processedCandidates % 10 == 0) updateImprovementRate(patternsFoundInThisLevel, totalUtilityImprovement, processedCandidates);
        }
        
        // Final improvement rate update
        //updateImprovementRate(patternsFoundInThisLevel, totalUtilityImprovement, processedCandidates);
    }

    protected void sConcat(ArrayList<ProjectULinkList> projectedDB, HashMap<Integer, LastId> mapItemSConcatenationSwu, int parentUtility) throws IOException {
        
        for (Map.Entry<Integer, LastId> entry : mapItemSConcatenationSwu.entrySet()) {
            // Early termination check - only when we reach target utility
            if (improvRate < MINIMPROV && minUtility >= initial_utility_stop && (initStartTime+initMinTime) < System.currentTimeMillis()) {
                break;
            }
            if (olderUtil == minUtility && minUtility > 0) {
                //System.out.println("breaking!"); 
                return;
            }
            
            // Check if promising (PEU >= minUtility)
            if (entry.getValue().swu >= minUtility) {
                candidateNum += 1;
                //System.out.println("processedCandidates="+processedCandidates);
                
                int addItem = entry.getKey();
                int sumUtility = 0;
                int upperBound = 0;
                ArrayList<ProjectULinkList> newProjectULinkListDB = new ArrayList<>();
                
                // Build projected DB for extended pattern
                for (ProjectULinkList projectULinkList : projectedDB) {
                    ULinkList uLinkList = projectULinkList.getULinkList();
                    ArrayList<UPosition> uPositions = projectULinkList.getUPositions();
                    
                    Integer[] itemIndices = uLinkList.getItemIndices(addItem);
                    if (itemIndices == null) continue;
                    
                    int utilityInTXN = 0;
                    int ubInTXN = 0;
                    ArrayList<UPosition> newUPositions = new ArrayList<>();
                    
                    int maxPositionUtility = 0;
                    int uPositionNextItemsetPos = -1;
                    
                    // S-Concatenation: addItem should be in subsequent itemset
                    int addItemInd;
                    for (int i = 0, j = 0; j < itemIndices.length; j++) {
                        addItemInd = itemIndices[j];
                        //System.out.println("addItemInd="+addItemInd);
                        for (; i < uPositions.size(); i++) {
                            uPositionNextItemsetPos = uLinkList.nextItemsetPos(uPositions.get(i).index());
                            //System.out.println("uPositionNextItemsetPos="+uPositionNextItemsetPos);
                            
                            if (uPositionNextItemsetPos != -1 && uPositionNextItemsetPos <= addItemInd) {
                                if (maxPositionUtility < uPositions.get(i).utility())
                                    maxPositionUtility = uPositions.get(i).utility();
                            } else {
                                break;
                            }
                        }
                        
                        //System.out.println("(1)");
                        if (maxPositionUtility != 0) {
                            //System.out.println("(2)");
                            int curUtility = uLinkList.utility(addItemInd) + maxPositionUtility;
                            newUPositions.add(new UPosition(addItemInd, curUtility));
                            utilityInTXN = Math.max(utilityInTXN, curUtility);
                            ubInTXN = Math.max(ubInTXN, getUpperBound(uLinkList, addItemInd, curUtility));
                        }
                    }
                    //System.out.println("(3)");
                    if (newUPositions.size() > 0) {
                        //System.out.println("(4)");
                        newProjectULinkListDB.add(new ProjectULinkList(uLinkList, newUPositions, utilityInTXN));
                        sumUtility += utilityInTXN;
                        upperBound += ubInTXN;
                    }
                }
                //System.out.println("(5)");
                // Create new pattern (with -1 separator for S-concatenation)
                ArrayList<Integer> newHUSP = new ArrayList<>(prefix);
                newHUSP.add(-1);
                newHUSP.add(addItem);

                tryAddToTopK(newHUSP, sumUtility, initialTKList);
                
                // Continue exploring if child utility >= parent utility
                if (sumUtility >= parentUtility) {
                    //System.out.println("(7)");
                    prefix.add(-1);
                    prefix.add(addItem);
                    updateImprovRate(sumUtility, parentUtility);
                    explorePattern(prefix, newProjectULinkListDB, sumUtility); 
                    //System.out.println("(8)");
                    prefix.remove(prefix.size() - 1);
                    prefix.remove(prefix.size() - 1);
                }
                // If child utility < parent utility, we drop it (don't dive further)
            }
            else {
                return;
            }
            
            // Update improvement rate periodically
            //System.out.println("processedCandidates="+processedCandidates);
            //if (processedCandidates % 10 == 0) updateImprovementRate(patternsFoundInThisLevel, totalUtilityImprovement, processedCandidates);
        }
        //System.out.println("(10)");
        // Final improvement rate update
        //updateImprovementRate(patternsFoundInThisLevel, totalUtilityImprovement, processedCandidates);
    }

    private void updateImprovRate(int sumUtility, int parentUtility) {
        improvRate = ALPHA * (sumUtility - parentUtility) + (1 - ALPHA) * improvRate;
    }

    // Method to adjust heuristic parameters based on dataset characteristics
    private void adjustHeuristicParameters() {
        // Calculate dataset scale factor
        double sizeScale = Math.log10(Math.max(1000, dbSize)) / Math.log10(1000); // Scale based on size
        double utilityScale = Math.log10(Math.max(10000, totalUtil)) / Math.log10(10000); // Scale based on utility
        double kScale = Math.log10(Math.max(100, k)) / Math.log10(100); // Scale based on k
        
        // Combined scale factor
        double combinedScale = (sizeScale + utilityScale + kScale) / 3.0;
        
        // Adjust stagnation threshold - much more patient for large datasets
        if (dbSize >= 10000 && totalUtil >= 1000000) { // Large dataset like BIBLE
            maxStagnationIterations = Math.max(5000, (int)(2000 * combinedScale * k / 1000));
            ADAPTATION_INTERVAL = Math.max(500, k / 10); // Update less frequently
            
            // Set much lower initial adaptive threshold for large datasets
            adaptiveUtilityThreshold = (int) Math.max(1, totalUtil / (dbSize * 100)); // Very conservative start
        } else if (dbSize >= 5000 || totalUtil >= 500000) { // Medium dataset
            maxStagnationIterations = Math.max(2000, (int)(1000 * combinedScale));
            ADAPTATION_INTERVAL = Math.max(200, k / 20);
            adaptiveUtilityThreshold = (int) Math.max(1, totalUtil / (dbSize * 50));
        } else { // Small dataset
            maxStagnationIterations = Math.max(500, (int)(500 * combinedScale));
            ADAPTATION_INTERVAL = 100;
            adaptiveUtilityThreshold = (int) Math.max(1, totalUtil / (dbSize * 20));
        }
        
        /*System.out.println("Tuned parameters for dataset:");
        System.out.println("- Dataset size: " + dbSize + ", Total utility: " + totalUtil + ", k: " + k);
        System.out.println("- Combined scale factor: " + String.format("%.2f", combinedScale));
        System.out.println("- Max stagnation iterations: " + maxStagnationIterations);
        System.out.println("- Adaptation interval: " + ADAPTATION_INTERVAL);
        System.out.println("- Initial adaptive threshold: " + adaptiveUtilityThreshold);*/
    }

    // Call this method at the beginning of your mining process
    private void initializeHeuristics() {
        adjustHeuristicParameters();
        stagnationCounter = 0;
        lastBestUtility = 0;
        adaptiveUtilityThreshold = 0;
        iterationsSinceLastUpdate = 0;
        
        //System.out.println("Initialized heuristics with parameters:");
        //System.out.println("- Max stagnation iterations: " + maxStagnationIterations);
        //System.out.println("- Adaptation interval: " + ADAPTATION_INTERVAL);
    }

    // Helper method to update improvement rate (stagnation/utility/time-based stopping)
    private void updateImprovementRate(int patternsFound, int totalUtilityImprovement, int processedCandidates) {
        if (processedCandidates > 0) {
            // Pattern discovery rate
            double patternDiscoveryRate = (double) patternsFound / processedCandidates;
            
            // Utility improvement rate (normalized)
            double avgUtilityImprovement = totalUtilityImprovement > 0 ? (double) totalUtilityImprovement / processedCandidates : 0.0;
            double normalizedUtilityRate = Math.min(avgUtilityImprovement / 1000.0, 1.0);
            
            // Combined improvement rate (weighted combination)
            improvRate = (patternDiscoveryRate * 0.7) + (normalizedUtilityRate * 0.3);
            improvRate = Math.max(0.0, Math.min(improvRate, 2.0));
        }
        //System.out.println("new improvRate="+improvRate);
        if (olderUtil == minUtility && minUtility > 0) {
            //System.out.println("breaking!"); 
            return;
        }
    }

    private long computeInitialExplorationTime() {
        // --- Base setup ---
        double baseTime = 3000.0;  // 3 seconds base (much more reasonable)
        
        // --- Ratios ---
        double kRatio = Math.pow((double) k / 1000.0, 0.5);         // reduced from 0.6
        double dbRatio = Math.pow((double) dbSize / 50000.0, 0.3);  // much less DB influence, higher threshold
        
        // --- Sequence length factors (aggressive scaling for short sequences) ---
        double lenRatio;
        if (avgSeqLength <= 3.0) {
            // Ultra-short sequences (like Yoochoose) - minimal time needed
            lenRatio = 0.15;  // fixed very low ratio
        } else if (avgSeqLength <= 8.0) {
            // Short sequences - still need penalty
            lenRatio = Math.pow(avgSeqLength / 30.0, 1.2);  // very strong penalty
        } else if (avgSeqLength <= 20.0) {
            // Medium sequences
            lenRatio = Math.pow(avgSeqLength / 30.0, 0.7);  
        } else {
            // Long sequences
            lenRatio = Math.pow(avgSeqLength / 30.0, 0.4);  
        }
        
        // Max length - less influence for short sequences
        double maxLenRatio = Math.min(1.5, Math.pow(maxSeqLen / 100.0, 0.2));
        
        // --- Sequence diversity factor ---
        // If max >> avg, we have high variance, need more exploration
        double diversityRatio = 1.0;
        if (avgSeqLength > 0) {
            double variance = maxSeqLen / avgSeqLength;
            if (variance > 10.0) {
                diversityRatio = Math.min(1.5, 1.0 + Math.log10(variance / 10.0) * 0.3);
            }
        }
        
        // --- Utility factor ---
        double avgUtil = (double) totalUtil / Math.max(1, dbSize);
        double utilRatio = Math.pow(avgUtil / 500.0, 0.15); // reduced from 0.2 - less utility influence
        
        // --- Ultra-short sequence penalty ---
        double shortSeqPenalty = 1.0;
        if (avgSeqLength <= 4.0) {
            // For sequences like Yoochoose (avg=2.39), pattern space is very limited
            shortSeqPenalty = 0.2;  // reduce to 20% of computed time
        } else if (avgSeqLength <= 8.0) {
            shortSeqPenalty = 0.5;  // reduce to 50%
        }
        
        // --- Combine everything ---
        long timeMs = (long) (baseTime * kRatio * dbRatio * lenRatio * maxLenRatio * 
                             diversityRatio * utilRatio * shortSeqPenalty);
        
        // --- Very restrictive clamping ---
        long minTime = 500;   // 0.5 seconds minimum
        long maxTime;
        
        if (avgSeqLength <= 3.0) {
            maxTime = 2000;   // 2 seconds max for ultra-short (Yoochoose-like)
        } else if (avgSeqLength <= 8.0) {
            maxTime = 5000;   // 5 seconds max for short sequences  
        } else if (avgSeqLength <= 20.0) {
            maxTime = 10000;  // 10 seconds max for medium sequences
        } else {
            maxTime = 15000;  // 15 seconds max for long sequences
        }
        
        timeMs = Math.max(minTime, Math.min(timeMs, maxTime));
        
        return timeMs; // in milliseconds
    }

    private int computeEarlyStopThreshold() {
        /*
        double avgUtilPerSeq = (double) totalUtil / Math.max(dbSize, 1);
        
        // --- Inverse Linear K Factor: Threshold DECREASES as k increases ---
        double kFactor = Math.max(0.1, 12.0 - (k * 0.002));  // Starts high, decreases linearly
        
        // --- Length Factor: Account for sequence length variance ---
        double avgLengthFactor = 1.0 + (avgSeqLength / 100.0);
        double maxLengthBoost = Math.pow(maxSeqLen / 200.0, 0.5);  // Boost for very long max sequences
        double lengthVariance = maxSeqLen / Math.max(avgSeqLength, 1.0);  // High variance = higher threshold
        double varianceBoost = Math.min(3.0, lengthVariance / 10.0);  // Cap the boost
        double lengthFactor = avgLengthFactor * maxLengthBoost * varianceBoost;
        
        // --- Database Size Factor: Linear scaling ---
        double dbSizeFactor = 1.0 + (dbSize / 50000.0);  // Larger DBs = slightly higher threshold
        
        // --- Base Multiplier ---
        double baseMultiplier = 25.0;  // Increased to hit target ranges
        
        // --- Combined Linear Formula ---
        double threshold = avgUtilPerSeq * kFactor * lengthFactor * dbSizeFactor * baseMultiplier;
        
        return Math.max(1, (int) threshold);
        */
        double avgUtilPerSeq = (double) totalUtil / Math.max(dbSize, 1);

        // --- k Factor: penalize large k values ---
        double kFactor = 10.0 / Math.pow(k, 0.3);

        // --- Sequence Length Factor (combined average and max) ---
        double L = (avgSeqLength + maxSeqLen) / 2.0;
        double lengthFactor = Math.log(1 + L);

        // --- Database Size Factor (sublinear scaling) ---
        double dbFactor = Math.log(1 + Math.sqrt(dbSize));

        // --- Final Threshold Calculation ---
        double threshold = avgUtilPerSeq * kFactor * lengthFactor * dbFactor;

        return Math.max(1, (int) threshold);

    }
}
