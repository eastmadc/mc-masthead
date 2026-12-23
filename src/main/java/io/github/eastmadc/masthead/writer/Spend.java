package io.github.eastmadc.masthead.writer;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.YearMonth;
import java.util.function.Consumer;

/**
 * writer.monthly-budget-usd: a small dollar ledger, data/spend.json = {"month":"2026-11","usd":1.23,"alerted":"2026-11"}.
 * The paid writers call {@link #check(double)} before each attempt and {@link #add(double)} after its outcome. Once the month's total reaches
 * the budget, every paid call throws (so the paper comes out plain) and the owner is told once that month. It fails
 * closed: check saves pending before money is spent. Only a later JVM can settle an interrupted request at its
 * saved maximum. A reload, missing price or failed write leaves the marker in place. The existing
 * edition lock serializes writers; this ledger is not a multi-process billing service. Atomic rename is not a guarantee
 * against power loss (there is no fsync). Overshoot is at most the one accounted attempt that crossed the line.
 * Budget 0 = no cap, no ledger.
 */
public final class Spend {
    // The same start time survives /masthead reload and even a new plugin class loader.
    private static final long SERVER_START = serverStart();

    private static long serverStart() {
        try {
            return java.lang.management.ManagementFactory.getRuntimeMXBean().getStartTime();
        } catch (RuntimeException | LinkageError e) {
            return 0;   // cannot distinguish a restart from a reload
        }
    }

    private final Path file;
    private final double budget;
    private final Consumer<String> alert;

    /** alert: told once a month, in plain words, when the budget is reached. */
    public Spend(Path file, double budgetUsd, Consumer<String> alert) {
        this.file = file;
        this.budget = budgetUsd;
        this.alert = alert == null ? m -> { } : alert;
    }

    /** True when there is a budget to count against. */
    public boolean on() {
        return budget > 0;
    }

    /** Before a paid call: throws when this month's budget is used up or the ledger can't be read or saved. */
    public void check() throws IOException {
        check(Double.NaN);
    }

    /** NaN means no price. Only a known free service may reserve zero. */
    void check(double maximum) throws IOException {
        if (budget <= 0) return;
        synchronized (Spend.class) {
            reserve(current(), maximum);
        }
    }

    private void reserve(JsonObject o, double maximum) throws IOException {
        if (o.get("usd").getAsDouble() < budget) {
            clearMarker(o);
            o.addProperty("pending", true);
            if (SERVER_START > 0 && Double.isFinite(maximum) && maximum >= 0) {
                o.addProperty("serverStart", SERVER_START);
                o.addProperty("maxUsd", maximum);
                if (maximum == 0) o.addProperty("free", true);
            }
            write(o);   // persisted before the request, so a failed settlement cannot silently become a fresh start
            return;
        }
        String month = YearMonth.now().toString();
        if (!month.equals(o.has("alerted") ? o.get("alerted").getAsString() : "")) {
            o.addProperty("alerted", month);
            write(o);
            alert.accept(String.format(java.util.Locale.ROOT, "The AI writer has used this month's budget ($%.2f of $%.2f, writer.monthly-budget-usd). "
                    + "The paper comes out plain until next month, or until you raise the budget and run /masthead reload.", o.get("usd").getAsDouble(), budget));
        }
        throw new IOException(String.format(java.util.Locale.ROOT, "monthly AI budget reached ($%.2f of $%.2f)", o.get("usd").getAsDouble(), budget));
    }

    /** True when optional paid calls should wait: a request is unsettled, under 10% of the budget is left, or the ledger can't be read. */
    public boolean low() {
        if (budget <= 0) return false;
        try {
            return current().get("usd").getAsDouble() >= 0.9 * budget;
        } catch (IOException e) {
            return true;
        }
    }

    /** For /masthead status: null, or one line saying that paid AI is off (a request is unsettled, or the ledger can't be read) and what to do. */
    public String locked() {
        if (budget <= 0) return null;
        try {
            current();
            return null;
        } catch (IOException e) { /* can't be read: check() refuses paid calls then too */ }
        return "AI spend ledger locked: " + file + " has an unsettled request or can't be read. The paper comes out plain until you fix it: see docs/LEDGER-RECOVERY.md.";
    }

    /**
     * After a paid call: adds its cost. A ledger that can't be saved is logged, not thrown: the reply is already paid
     * for, so it is kept. The marker blocks this server run. Log the charge for reconciliation before restarting.
     */
    public void addPaid(double usd, java.util.logging.Logger log) {
        try {
            add(usd);
        } catch (IOException e) {
            if (log != null) log.warning(e.getMessage() + String.format(java.util.Locale.ROOT,
                    "; unrecorded cost $%.6f; this reply is kept, and paid AI stops until the pending request is reconciled", usd));
        }
    }

    /** Settle a request: add its cost (zero only for a known unbilled outcome), then clear pending in the same write. */
    public void add(double usd) throws IOException {
        if (budget <= 0) return;
        if (!Double.isFinite(usd) || usd < 0) throw new IOException("invalid AI cost; the pending request must be reconciled");
        synchronized (Spend.class) {
            JsonObject o = read();
            o.addProperty("usd", Math.round((o.get("usd").getAsDouble() + usd) * 1e6) / 1e6);
            clearMarker(o);
            write(o);
        }
    }

    private static void clearMarker(JsonObject o) {
        o.remove("pending");
        o.remove("serverStart");
        o.remove("maxUsd");
        o.remove("free");
    }

    // Status, optional calls and the writer use different Spend instances. Settle once, before rolling months.
    private JsonObject current() throws IOException {
        synchronized (Spend.class) {
            JsonObject o = read();
            if (!o.has("pending") || !o.get("pending").getAsBoolean()) return o;
            if (!recoverable(o))
                throw new IOException("the AI spend ledger (" + file.getFileName() + ") has an unsettled request; paid AI is off until its cost is reconciled and pending is removed");
            BigDecimal maximum = BigDecimal.valueOf(o.get("maxUsd").getAsDouble()).setScale(6, RoundingMode.CEILING);
            BigDecimal total = BigDecimal.valueOf(o.get("usd").getAsDouble()).add(maximum);
            if (!Double.isFinite(total.doubleValue())) throw new IOException("invalid recovered AI cost");
            o.addProperty("usd", total);
            clearMarker(o);
            write(o);
            java.util.logging.Logger.getLogger("Masthead").warning("Counted $" + maximum.toPlainString()
                    + " for an interrupted AI request in " + o.get("month").getAsString() + ".");
            return read();
        }
    }

    private static boolean recoverable(JsonObject o) {
        if (!o.has("serverStart") || !o.has("maxUsd") || !o.get("serverStart").isJsonPrimitive()
                || !o.getAsJsonPrimitive("serverStart").isNumber() || !o.get("maxUsd").isJsonPrimitive()
                || !o.getAsJsonPrimitive("maxUsd").isNumber()) return false;
        try {
            long start = Long.parseLong(o.get("serverStart").getAsString());
            double amount = o.get("maxUsd").getAsDouble();
            if (start <= 0 || start >= SERVER_START || !Double.isFinite(amount)) return false;
            if (!o.has("free")) return amount > 0;
            return o.get("maxUsd").getAsBigDecimal().signum() == 0 && new com.google.gson.JsonPrimitive(true).equals(o.get("free"));
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** This month's ledger; a new month starts at 0. A missing file is a fresh start; a broken one throws. */
    private JsonObject read() throws IOException {
        String month = YearMonth.now().toString();
        JsonObject fresh = new JsonObject();
        fresh.addProperty("month", month);
        fresh.addProperty("usd", 0.0);
        if (Files.notExists(file)) return fresh;
        try {
            JsonObject o = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            if (!o.getAsJsonPrimitive("usd").isNumber() || !o.getAsJsonPrimitive("month").isString()
                    || YearMonth.parse(o.get("month").getAsString()).isAfter(YearMonth.now())
                    || (o.has("alerted") && !o.getAsJsonPrimitive("alerted").isString()))
                throw new IllegalStateException("bad ledger month or amount");
            double usd = o.get("usd").getAsDouble();
            if (!(usd >= 0) || Double.isInfinite(usd)) throw new IllegalStateException("bad usd");
            if (o.has("pending") && (!o.get("pending").isJsonPrimitive() || !o.get("pending").getAsJsonPrimitive().isBoolean()))
                throw new IllegalStateException("bad pending flag");
            // A new month must not erase an unresolved request from the previous one.
            return (o.has("pending") && o.get("pending").getAsBoolean()) || month.equals(o.get("month").getAsString()) ? o : fresh;
        } catch (IOException | RuntimeException e) {
            throw new IOException("the AI spend ledger (" + file.getFileName() + ") can't be read, so paid AI is off until it is reconciled and repaired ("
                    + e.getClass().getSimpleName() + ")");
        }
    }

    private void write(JsonObject o) throws IOException {
        try {
            io.github.eastmadc.masthead.pipeline.Housekeeping.createPrivateDirs(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".new");
            Files.writeString(tmp, o.toString(), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException e) {
            throw new IOException("the AI spend ledger (" + file.getFileName() + ") can't be saved, so paid AI is off until the data folder is writable ("
                    + e.getClass().getSimpleName() + ")");
        }
    }
}
