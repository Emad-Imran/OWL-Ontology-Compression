package com.owlstudy;

import com.github.luben.zstd.Zstd;
import net.jpountz.lz4.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

public class Compress {

    // === HARDCODED PATHS (your environment) ===
    private static final Path ORIGINAL_FILE   = Paths.get("C:\\Users\\emad\\Documents\\owl_compression\\data\\original\\00007.owl_functional.owl");
    private static final Path BENCH_IRIS_CSV  = Paths.get("C:\\Users\\emad\\Documents\\owl_compression\\results\\bench_iris.csv");
    private static final Path BENCH_LITS_CSV  = Paths.get("C:\\Users\\emad\\Documents\\owl_compression\\results\\bench_literals.csv");
    private static final Path IRIS_JSONL      = Paths.get("C:\\Users\\emad\\Documents\\owl_compression\\results\\iris.jsonl");
    private static final Path LITS_JSONL      = Paths.get("C:\\Users\\emad\\Documents\\owl_compression\\results\\literals.jsonl");

    private static final Path SMAZ2_EXE       = Paths.get("C:\\Users\\emad\\Documents\\owl_compression\\tools\\smaz2.exe");            // file-mode: c/d in out
    private static final Path UNISHOX_EXE     = Paths.get("C:\\Users\\emad\\Documents\\owl_compression\\tools\\unishox2_runner.exe");   // pipe-mode: [-d]

    private static final Path OUTPUT_DIR      = Paths.get("C:\\Users\\emad\\Documents\\owl_compression\\App.java\\target");

    // ---- CSV header ----
    private static final String[] CSV_HEADER = {
            "dataset", "algorithm", "originalByt", "compressed", "compMillis", "decMillis", "verified"
    };

    public static void main(String[] args) {
        try {
            System.out.println("[Compress] started @ " + LocalDateTime.now());

            Files.createDirectories(OUTPUT_DIR);
            Files.createDirectories(BENCH_IRIS_CSV.getParent());
            Files.createDirectories(BENCH_LITS_CSV.getParent());

            // Load dataset text (used only as fallback demo if JSONL files are missing)
            String owlText = Files.readString(ORIGINAL_FILE, StandardCharsets.UTF_8);

            // Load rows from JSONL or fallback to the OWL text line
            List<String> iris = loadJsonlOrDemo(IRIS_JSONL, owlText);
            List<String> literals = loadJsonlOrDemo(LITS_JSONL, owlText);

            benchDataset("iris", iris, BENCH_IRIS_CSV);
            benchDataset("literals", literals, BENCH_LITS_CSV);

            System.out.println("[Compress] done @ " + LocalDateTime.now());
        } catch (Exception e) {
            e.printStackTrace();
            System.exit(2);
        }
    }

    // ========================= BENCH CORE =========================

    private static void benchDataset(String datasetName, List<String> rows, Path csvPath) throws IOException {
        StringBuilder sb = new StringBuilder(4096);
        writeCsvLine(sb, CSV_HEADER);

        for (String s : rows) {
            byte[] original = s.getBytes(StandardCharsets.UTF_8);

            // --- GZIP (Java) ---
            try {
                Proc.RunResult enc = gzipCompress(original);
                Proc.RunResult dec = gzipDecompress(enc.stdout);
                boolean ok = Arrays.equals(original, dec.stdout);
                appendCsv(sb, datasetName, "gzip", original.length, enc.stdout.length, enc.millis, dec.millis, ok);
            } catch (Exception ex) {
                appendCsv(sb, datasetName, "gzip", original.length, -1, -1, -1, false);
            }

            // --- Zstd (JNI) ---
            try {
                Proc.RunResult enc = zstdCompress(original);
                Proc.RunResult dec = zstdDecompress(enc.stdout, original.length);
                boolean ok = Arrays.equals(original, dec.stdout);
                appendCsv(sb, datasetName, "zstd", original.length, enc.stdout.length, enc.millis, dec.millis, ok);
            } catch (Exception ex) {
                appendCsv(sb, datasetName, "zstd", original.length, -1, -1, -1, false);
            }

            // --- LZ4 (Java)
            try {
                Lz4Out res = lz4RoundTrip(original);
                appendCsv(sb, datasetName, "lz4", original.length, res.compressedLen, res.compMs, res.decMs, res.verified);
            } catch (Exception ex) {
                appendCsv(sb, datasetName, "lz4", original.length, -1, -1, -1, false);
            }

            // --- smaz2.exe (file mode) ---
            if (Files.isRegularFile(SMAZ2_EXE)) {
                try {
                    Smaz2Out res = smaz2RoundTrip(original);
                    appendCsv(sb, datasetName, "smaz2", original.length, res.compressedLen, res.compMs, res.decMs, res.verified);
                } catch (Exception ex) {
                    appendCsv(sb, datasetName, "smaz2", original.length, -1, -1, -1, false);
                }
            } else {
                appendCsv(sb, datasetName, "smaz2", original.length, -1, -1, -1, false);
            }

            // --- unishox2_runner.exe (pipe mode) ---
            if (Files.isRegularFile(UNISHOX_EXE)) {
                try {
                    UnishoxOut res = unishoxRoundTrip(original);
                    appendCsv(sb, datasetName, "unishox2", original.length, res.compressedLen, res.compMs, res.decMs, res.verified);
                } catch (Exception ex) {
                    appendCsv(sb, datasetName, "unishox2", original.length, -1, -1, -1, false);
                }
            } else {
                appendCsv(sb, datasetName, "unishox2", original.length, -1, -1, -1, false);
            }
        }

        Files.writeString(csvPath, sb.toString(), StandardCharsets.UTF_8);
        System.out.println("[" + datasetName + "] -> " + csvPath);
    }

    // ========================= IMPLEMENTATIONS =========================

    // --- GZIP ---
    private static Proc.RunResult gzipCompress(byte[] in) throws IOException {
        long t0 = System.nanoTime();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (GZIPOutputStream gos = new GZIPOutputStream(bos)) { gos.write(in); }
        byte[] out = bos.toByteArray();
        long ms = (System.nanoTime() - t0) / 1_000_000;
        return new Proc.RunResult(0, out, "", ms);
    }

    private static Proc.RunResult gzipDecompress(byte[] in) throws IOException {
        long t0 = System.nanoTime();
        try (GZIPInputStream gis = new GZIPInputStream(new ByteArrayInputStream(in))) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            gis.transferTo(bos);
            byte[] out = bos.toByteArray();
            long ms = (System.nanoTime() - t0) / 1_000_000;
            return new Proc.RunResult(0, out, "", ms);
        }
    }

    // --- Zstd ---
    private static Proc.RunResult zstdCompress(byte[] in) {
        long t0 = System.nanoTime();
        byte[] out = Zstd.compress(in, 3);
        long ms = (System.nanoTime() - t0) / 1_000_000;
        return new Proc.RunResult(0, out, "", ms);
    }

    private static Proc.RunResult zstdDecompress(byte[] in, int originalSize) {
        long t0 = System.nanoTime();
        byte[] out = Zstd.decompress(in, originalSize);
        long ms = (System.nanoTime() - t0) / 1_000_000;
        return new Proc.RunResult(0, out, "", ms);
    }

    // --- LZ4 (Java) ---
    private record Lz4Out(int compressedLen, long compMs, long decMs, boolean verified) {}
    private static Lz4Out lz4RoundTrip(byte[] original) {
        LZ4Factory factory = LZ4Factory.fastestInstance();
        LZ4Compressor compressor = factory.fastCompressor();
        LZ4FastDecompressor decompressor = factory.fastDecompressor();

        long t0 = System.nanoTime();
        int maxLen = compressor.maxCompressedLength(original.length);
        byte[] comp = new byte[maxLen];
        int compLen = compressor.compress(original, 0, original.length, comp, 0, maxLen);
        long compMs = (System.nanoTime() - t0) / 1_000_000;

        t0 = System.nanoTime();
        byte[] restored = new byte[original.length];
        decompressor.decompress(comp, 0, restored, 0, original.length);
        long decMs = (System.nanoTime() - t0) / 1_000_000;

        return new Lz4Out(compLen, compMs, decMs, Arrays.equals(original, restored));
    }

    // --- smaz2.exe (file-mode CLI) ---
    private record Smaz2Out(int compressedLen, long compMs, long decMs, boolean verified) {}
    private static Smaz2Out smaz2RoundTrip(byte[] original) throws Exception {
        Path in  = Files.createTempFile("smaz2_in_", ".bin");
        Path out = Files.createTempFile("smaz2_out_", ".bin");
        Path back = Files.createTempFile("smaz2_back_", ".bin");
        try {
            Files.write(in, original);
            Proc.RunResult enc = Proc.runFiles(SMAZ2_EXE, "c", in.toString(), out.toString());
            byte[] comp = Files.readAllBytes(out);
            Proc.RunResult dec = Proc.runFiles(SMAZ2_EXE, "d", out.toString(), back.toString());
            byte[] round = Files.readAllBytes(back);
            return new Smaz2Out(comp.length, enc.millis, dec.millis, Arrays.equals(original, round));
        } finally {
            Files.deleteIfExists(in);
            Files.deleteIfExists(out);
            Files.deleteIfExists(back);
        }
    }

    // --- unishox2_runner.exe (pipe-mode CLI) ---
    private record UnishoxOut(int compressedLen, long compMs, long decMs, boolean verified) {}
    private static UnishoxOut unishoxRoundTrip(byte[] original) throws Exception {
        Proc.RunResult enc = Proc.runPipeWithArgs(UNISHOX_EXE, original);
        Proc.RunResult dec = Proc.runPipeWithArgs(UNISHOX_EXE, enc.stdout, "-d");
        return new UnishoxOut(enc.stdout.length, enc.millis, dec.millis, Arrays.equals(original, dec.stdout));
    }

    // ========================= UTIL =========================

    private static List<String> loadJsonlOrDemo(Path jsonlPath, String fallback) throws IOException {
        if (Files.isRegularFile(jsonlPath)) {
            return Files.readAllLines(jsonlPath, StandardCharsets.UTF_8);
        }
        return List.of(fallback);
    }

    private static void appendCsv(StringBuilder sb, String dataset, String algo,
                                  int orig, int comp, long compMs, long decMs, boolean ok) {
        writeCsvLine(sb, new String[]{
                dataset, algo,
                Integer.toString(orig),
                Integer.toString(comp),
                Long.toString(compMs),
                Long.toString(decMs),
                ok ? "TRUE" : "false"
        });
    }

    private static void writeCsvLine(StringBuilder sb, String[] cols) {
        for (int i = 0; i < cols.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(cols[i]);
        }
        sb.append('\n');
    }

    // ---- Process helper ----
    static final class Proc {
        static final class RunResult {
            final int exitCode; final byte[] stdout; final String stderr; final long millis;
            RunResult(int c, byte[] o, String e, long ms) { exitCode = c; stdout = o; stderr = e; millis = ms; }
        }

        static RunResult runFiles(Path exe, String... args) throws IOException, InterruptedException {
            List<String> cmd = new ArrayList<>();
            cmd.add(exe.toString());
            cmd.addAll(Arrays.asList(args));
            ProcessBuilder pb = new ProcessBuilder(cmd);
            long t0 = System.nanoTime();
            Process p = pb.start();
            byte[] out = readAll(p.getInputStream());
            String err = new String(readAll(p.getErrorStream()), StandardCharsets.UTF_8);
            int code = p.waitFor();
            long ms = (System.nanoTime() - t0) / 1_000_000;
            return new RunResult(code, out, err, ms);
        }

        static RunResult runPipeWithArgs(Path exe, byte[] input, String... args) throws IOException, InterruptedException {
            List<String> cmd = new ArrayList<>();
            cmd.add(exe.toString());
            cmd.addAll(Arrays.asList(args));
            ProcessBuilder pb = new ProcessBuilder(cmd);
            long t0 = System.nanoTime();
            Process p = pb.start();
            try (OutputStream os = p.getOutputStream()) { os.write(input); }
            byte[] out = readAll(p.getInputStream());
            String err = new String(readAll(p.getErrorStream()), StandardCharsets.UTF_8);
            int code = p.waitFor();
            long ms = (System.nanoTime() - t0) / 1_000_000;
            return new RunResult(code, out, err, ms);
        }

        private static byte[] readAll(InputStream is) throws IOException {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] tmp = new byte[8192];
            int n; while ((n = is.read(tmp)) != -1) buf.write(tmp, 0, n);
            return buf.toByteArray();
        }
    }
}
