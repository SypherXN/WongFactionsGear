package dev.sypherxn.customenchantments.sim.compare;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Append-only comparison log ({@code LOG.tsv} + {@code LOG.md}) and provenance fingerprints. */
public final class CompareLog {

    public static final List<String> COLUMNS = List.of("id", "date", "status", "spec", "spec_hash", "summary",
            "policy", "trials", "baseline_trials", "mirror_trials", "seed", "ce_slot_cap", "commit", "dirty",
            "tuning_fingerprint", "output", "headline");
    public static final String HEADER = String.join("\t", COLUMNS);
    private static final String MD_HEADER = """
            # Comparison log

            Append-only log of simulator comparisons, oldest first. Machine-readable copy: `LOG.tsv`.
            Tuning fingerprints are SHA-256 over `Enchantments.yml` + `sets.yml`; `n/a` marks a backfilled
            study from before fingerprinting. `compare-log` flags entries whose fingerprint is stale.

            """;

    /** One log row; every column is a string so backfilled rows can carry {@code n/a}. */
    public record Entry(String id, String date, String status, String spec, String specHash, String summary,
                        String policy, String trials, String baselineTrials, String mirrorTrials, String seed,
                        String ceSlotCap, String commit, String dirty, String tuningFingerprint, String output,
                        String headline) {

        public boolean backfilled() {
            return "backfilled".equalsIgnoreCase(status);
        }

        public boolean fingerprintKnown() {
            return tuningFingerprint != null && !tuningFingerprint.isBlank()
                    && !tuningFingerprint.equalsIgnoreCase("n/a");
        }

        String row() {
            final String[] values = {id, date, status, spec, specHash, summary, policy, trials, baselineTrials,
                    mirrorTrials, seed, ceSlotCap, commit, dirty, tuningFingerprint, output, headline};
            final StringBuilder out = new StringBuilder();
            for (int i = 0; i < values.length; i++) {
                if (i > 0) out.append('\t');
                out.append(sanitize(values[i]));
            }
            return out.toString();
        }
    }

    private CompareLog() {}

    public static String sha256File(final Path path) throws IOException {
        return sha256(Files.readAllBytes(path));
    }

    public static String sha256(final byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** Hash of the tuning inputs that define combat numbers: Enchantments.yml and sets.yml. */
    public static String tuningFingerprint(final Path resourcesDir) throws IOException {
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (final String file : List.of("Enchantments.yml", "sets.yml")) {
                digest.update(file.getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
                digest.update(Files.readAllBytes(resourcesDir.resolve(file)));
                digest.update((byte) 0);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public static List<Entry> read(final Path root) throws IOException {
        final Path tsv = root.resolve("LOG.tsv");
        if (!Files.isRegularFile(tsv)) return List.of();
        final List<String> lines = Files.readAllLines(tsv, StandardCharsets.UTF_8);
        final List<Entry> entries = new ArrayList<>();
        boolean headerSeen = false;
        for (int i = 0; i < lines.size(); i++) {
            final String line = lines.get(i);
            if (line.isBlank()) continue;
            if (!headerSeen) {
                if (!line.equals(HEADER)) {
                    throw new IllegalArgumentException(tsv + ":" + (i + 1) + ": unexpected LOG.tsv header");
                }
                headerSeen = true;
                continue;
            }
            final String[] fields = line.split("\t", -1);
            if (fields.length != COLUMNS.size()) {
                throw new IllegalArgumentException(tsv + ":" + (i + 1) + ": expected " + COLUMNS.size()
                        + " columns but found " + fields.length);
            }
            entries.add(new Entry(fields[0], fields[1], fields[2], fields[3], fields[4], fields[5], fields[6],
                    fields[7], fields[8], fields[9], fields[10], fields[11], fields[12], fields[13], fields[14],
                    fields[15], fields[16]));
        }
        return entries;
    }

    /** Appends one entry to LOG.tsv and LOG.md, creating the root directory and headers when needed. */
    public static void append(final Path root, final Entry entry) throws IOException {
        Files.createDirectories(root);
        final Path tsv = root.resolve("LOG.tsv");
        if (!Files.exists(tsv) || Files.size(tsv) == 0) {
            Files.writeString(tsv, HEADER + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
        }
        final String existing = Files.readString(tsv, StandardCharsets.UTF_8);
        final String separator = existing.endsWith("\n") ? "" : "\n";
        Files.writeString(tsv, separator + entry.row() + "\n", StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);

        final Path md = root.resolve("LOG.md");
        if (!Files.exists(md) || Files.size(md) == 0) {
            Files.writeString(md, MD_HEADER, StandardCharsets.UTF_8, StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
        }
        final String mdExisting = Files.readString(md, StandardCharsets.UTF_8);
        final String mdSeparator = mdExisting.endsWith("\n\n") || mdExisting.isEmpty() ? ""
                : mdExisting.endsWith("\n") ? "\n" : "\n\n";
        final StringBuilder section = new StringBuilder();
        section.append(mdSeparator).append("## ").append(entry.id()).append("\n\n");
        section.append("- date: ").append(entry.date()).append('\n');
        section.append("- status: ").append(entry.status()).append('\n');
        section.append("- spec: `").append(entry.spec()).append("` (sha256 `").append(entry.specHash())
                .append("`)\n");
        section.append("- summary: ").append(entry.summary()).append('\n');
        section.append("- policy: ").append(entry.policy()).append('\n');
        section.append("- trials: ").append(entry.trials()).append(" ordinary, ")
                .append(entry.baselineTrials()).append(" baseline row/col, ")
                .append(entry.mirrorTrials()).append(" baseline mirror; seed ").append(entry.seed())
                .append("; ce slot cap ").append(entry.ceSlotCap()).append('\n');
        section.append("- git: ").append(entry.commit()).append(" (dirty: ").append(entry.dirty()).append(")\n");
        section.append("- tuning fingerprint: ").append(entry.tuningFingerprint()).append('\n');
        section.append("- output: `").append(entry.output()).append("`\n\n");
        for (final String line : entry.headline().split(" \\| ")) {
            section.append("- ").append(line).append('\n');
        }
        section.append('\n');
        Files.writeString(md, section.toString(), StandardCharsets.UTF_8, StandardOpenOption.CREATE,
                StandardOpenOption.APPEND);
    }

    /** Current git commit and dirty flag, or {@code n/a} outside a git checkout. */
    public static String[] gitInfo() {
        final String commit = git("rev-parse", "HEAD");
        final String status = git("status", "--porcelain");
        if (commit == null) return new String[]{"n/a", "n/a"};
        return new String[]{commit, status == null ? "n/a" : status.isBlank() ? "false" : "true"};
    }

    private static String git(final String... args) {
        try {
            final List<String> command = new ArrayList<>();
            command.add("git");
            command.addAll(List.of(args));
            final Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            final String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return null;
            }
            return process.exitValue() == 0 ? output : null;
        } catch (Exception ex) {
            return null;
        }
    }

    public static String sanitize(final String value) {
        if (value == null) return "n/a";
        return value.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ').trim();
    }
}
