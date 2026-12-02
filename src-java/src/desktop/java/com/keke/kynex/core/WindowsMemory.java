package com.keke.kynex.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.sun.jna.IntegerType;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.WString;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static com.keke.kynex.core.JsonFiles.text;

/**
 * System-wide Windows memory monitor and deep 2-pass memory cleaner:
 * - Per-process working set trimming (K32EnumProcesses + ProcessHandle)
 * - Kernel global working sets (MemoryEmptyWorkingSets)
 * - System file cache working set flush (SystemFileCacheInformation + SetSystemFileCacheSize)
 * - Registry hive cache flush (SystemRegistryReconciliationInformation)
 * - Modified page list flush (MemoryFlushModifiedList)
 * - Standby & low-priority standby list purge (MemoryPurgeStandbyList)
 * - Cross-process identical physical page combining (SystemCombinePhysicalMemoryInformation)
 */
public final class WindowsMemory {
    private static final int PROCESS_SET_QUOTA = 0x0100;
    private static final int PROCESS_QUERY_LIMITED_INFORMATION = 0x1000;
    private static final int TRIM_ACCESS = PROCESS_SET_QUOTA | PROCESS_QUERY_LIMITED_INFORMATION;

    private static final int TOKEN_QUERY = 0x0008;
    private static final int TOKEN_ADJUST_PRIVILEGES = 0x0020;
    private static final int TOKEN_ELEVATION_CLASS = 20;
    private static final int SE_PRIVILEGE_ENABLED = 0x0002;

    private static final int SYSTEM_FILE_CACHE_INFORMATION = 21;
    private static final int SYSTEM_MEMORY_LIST_INFORMATION = 80;
    private static final int SYSTEM_COMBINE_PHYSICAL_MEMORY_INFORMATION = 130;
    private static final int SYSTEM_REGISTRY_RECONCILIATION_INFORMATION = 155;

    private static final int MEMORY_EMPTY_WORKING_SETS = 2;
    private static final int MEMORY_FLUSH_MODIFIED_LIST = 3;
    private static final int MEMORY_PURGE_STANDBY_LIST = 4;
    private static final int MEMORY_PURGE_LOW_PRIORITY_STANDBY_LIST = 5;

    private static final int SEE_MASK_NOCLOSEPROCESS = 0x00000040;
    private static final int SW_HIDE = 0;
    private static final int ERROR_CANCELLED = 1223;
    private static final int WAIT_OBJECT_0 = 0;

    static final int FLAG_WORKING_SETS = 1;
    static final int FLAG_MODIFIED_LIST = 1 << 1;
    static final int FLAG_STANDBY_LIST = 1 << 2;
    static final int FLAG_SYSTEM_FILE_CACHE = 1 << 3;
    static final int FLAG_COMBINE_PAGES = 1 << 4;
    static final int FLAG_ALL_DEEP =
        FLAG_WORKING_SETS | FLAG_MODIFIED_LIST | FLAG_STANDBY_LIST | FLAG_SYSTEM_FILE_CACHE | FLAG_COMBINE_PAGES;

    private WindowsMemory() {}

    /** Entry point used when elevated via Windows UAC (runas) for a full system-wide deep clean. */
    public static void main(String[] args) {
        if (args.length < 2 || !"--deep-clean".equals(args[0])) {
            System.exit(2);
            return;
        }
        Path output = Path.of(args[1]);
        int flags = args.length >= 3 ? parseFlags(args[2]) : FLAG_ALL_DEEP;
        try {
            JsonObject result = runDeepCleanInProcess(flags);
            JsonFiles.atomicWrite(output, JsonFiles.JSON.toJson(result).getBytes(StandardCharsets.UTF_8));
            System.exit(0);
        } catch (Exception failure) {
            try {
                var error = new JsonObject();
                error.addProperty("error", failure.getMessage() == null ? "系统内存深度清理失败" : failure.getMessage());
                JsonFiles.atomicWrite(output, JsonFiles.JSON.toJson(error).getBytes(StandardCharsets.UTF_8));
            } catch (IOException ignored) {
                // Best effort error reporting.
            }
            System.exit(1);
        }
    }

    static JsonObject status() throws IOException {
        var mem = new MemoryStatusEx();
        if (!KernelApi.API.GlobalMemoryStatusEx(mem)) {
            throw new IOException("无法读取系统内存状态");
        }
        long total = mem.ullTotalPhys;
        long available = Math.min(total, Math.max(0L, mem.ullAvailPhys));
        long used = Math.max(0L, total - available);
        int loadPercent = total > 0
            ? (int) Math.min(100, Math.max(0, mem.dwMemoryLoad > 0 ? mem.dwMemoryLoad : Math.round(used * 100.0 / total)))
            : 0;

        long systemCacheBytes = 0L;
        long commitUsedBytes = 0L;
        long commitLimitBytes = 0L;
        int processCount = 0;

        var perf = new PerformanceInformation();
        if (KernelApi.API.K32GetPerformanceInfo(perf, perf.size())) {
            long pageSize = Math.max(4096L, perf.PageSize.longValue());
            systemCacheBytes = Math.max(0L, perf.SystemCache.longValue() * pageSize);
            commitUsedBytes = Math.max(0L, perf.CommitTotal.longValue() * pageSize);
            commitLimitBytes = Math.max(commitUsedBytes, perf.CommitLimit.longValue() * pageSize);
            processCount = Math.max(0, perf.ProcessCount);
        }

        long launcherWorkingSet = currentTreeWorkingSet();

        var result = new JsonObject();
        result.addProperty("totalBytes", total);
        result.addProperty("availableBytes", available);
        result.addProperty("usedBytes", used);
        result.addProperty("loadPercent", loadPercent);
        result.addProperty("systemCacheBytes", systemCacheBytes);
        result.addProperty("commitUsedBytes", commitUsedBytes);
        result.addProperty("commitLimitBytes", commitLimitBytes);
        result.addProperty("processCount", processCount);
        result.addProperty("launcherWorkingSetBytes", launcherWorkingSet);
        result.addProperty("elevated", isElevated());
        result.addProperty("timestamp", System.currentTimeMillis());
        return result;
    }

    static JsonObject optimize() throws IOException {
        return optimize(new JsonObject());
    }

    static JsonObject optimize(JsonObject options) throws IOException {
        String mode = text(options, "mode", "standard");
        int flags = flagsFromOptions(options);
        if ("deep".equalsIgnoreCase(mode)) {
            if (isElevated()) {
                return runDeepCleanInProcess(flags);
            }
            return runDeepCleanElevated(flags);
        }
        // If launcher is already running elevated, standard calls also get full deep cleaning with zero UAC prompt.
        if (isElevated()) {
            return runDeepCleanInProcess(flags);
        }
        return runStandardClean();
    }

    private static JsonObject runStandardClean() throws IOException {
        long startNanos = System.nanoTime();
        JsonObject before = status();
        List<String> steps = new ArrayList<>();

        System.gc();

        // Pass 1: Trim all accessible user processes across the OS.
        TrimSummary pass1 = trimAllAccessibleProcesses();
        sleepQuietly(120);
        // Pass 2: Catch secondary working-set pages released by browsers/Electron/Java apps after pass 1.
        System.gc();
        TrimSummary pass2 = trimAllAccessibleProcesses();

        int trimmedProcesses = Math.max(pass1.trimmedProcesses, pass2.trimmedProcesses);
        long workingSetFreed = pass1.workingSetFreedBytes + pass2.workingSetFreedBytes;
        if (trimmedProcesses > 0) {
            steps.add("已深度整理 " + trimmedProcesses + " 个系统进程工作集");
        }

        sleepQuietly(220);
        JsonObject after = status();
        return buildResult("standard", false, before, after, trimmedProcesses, workingSetFreed, 0L, steps, startNanos);
    }

    private static JsonObject runDeepCleanInProcess(int flags) throws IOException {
        long startNanos = System.nanoTime();
        JsonObject before = status();
        List<String> steps = new ArrayList<>();

        enableSystemMemoryPrivileges();
        System.gc();

        int trimmedProcesses = 0;
        long workingSetFreed = 0L;

        // === Pass 1: Empty working sets, flush file/registry caches & modified pages, purge standby, combine pages ===
        if ((flags & FLAG_WORKING_SETS) != 0) {
            TrimSummary trim = trimAllAccessibleProcesses();
            trimmedProcesses = trim.trimmedProcesses;
            workingSetFreed = trim.workingSetFreedBytes;
            if (sendMemoryListCommand(MEMORY_EMPTY_WORKING_SETS)) {
                steps.add("全局进程工作集");
            } else if (trimmedProcesses > 0) {
                steps.add("用户进程工作集");
            }
        }

        if ((flags & FLAG_SYSTEM_FILE_CACHE) != 0) {
            boolean ntCache = flushSystemFileCacheNt();
            boolean k32Cache = KernelApi.API.SetSystemFileCacheSize(new SizeT(-1L), new SizeT(-1L), 0);
            if (ntCache || k32Cache) {
                steps.add("系统文件缓存");
            }
            if (flushRegistryCache()) {
                steps.add("系统注册表缓存");
            }
        }

        if ((flags & FLAG_MODIFIED_LIST) != 0 && sendMemoryListCommand(MEMORY_FLUSH_MODIFIED_LIST)) {
            steps.add("修改页列表");
            // Give Windows Memory Manager time to move flushed modified pages into the Standby List.
            sleepQuietly(200);
        }

        if ((flags & FLAG_STANDBY_LIST) != 0) {
            boolean lowPurged = sendMemoryListCommand(MEMORY_PURGE_LOW_PRIORITY_STANDBY_LIST);
            boolean allPurged = sendMemoryListCommand(MEMORY_PURGE_STANDBY_LIST);
            if (lowPurged || allPurged) {
                steps.add("备用内存列表");
            }
        }

        long combinedBytes = 0L;
        if ((flags & FLAG_COMBINE_PAGES) != 0) {
            long pageSize = currentPageSize();
            long combinedPages = combinePhysicalMemory();
            if (combinedPages >= 0) {
                combinedBytes = combinedPages * pageSize;
                steps.add("内存页合并");
            }
        }

        // === Pass 2: Follow-up sweep to reclaim pages released by Pass 1, file cache flush, and page combining ===
        sleepQuietly(150);
        if ((flags & FLAG_WORKING_SETS) != 0) {
            TrimSummary trim2 = trimAllAccessibleProcesses();
            trimmedProcesses = Math.max(trimmedProcesses, trim2.trimmedProcesses);
            workingSetFreed += trim2.workingSetFreedBytes;
            sendMemoryListCommand(MEMORY_EMPTY_WORKING_SETS);
        }
        if ((flags & FLAG_SYSTEM_FILE_CACHE) != 0) {
            flushSystemFileCacheNt();
            KernelApi.API.SetSystemFileCacheSize(new SizeT(-1L), new SizeT(-1L), 0);
        }
        if ((flags & FLAG_MODIFIED_LIST) != 0) {
            sendMemoryListCommand(MEMORY_FLUSH_MODIFIED_LIST);
            sleepQuietly(150);
        }
        if ((flags & FLAG_STANDBY_LIST) != 0) {
            sendMemoryListCommand(MEMORY_PURGE_LOW_PRIORITY_STANDBY_LIST);
            sendMemoryListCommand(MEMORY_PURGE_STANDBY_LIST);
        }
        trimHandle(KernelApi.API.GetCurrentProcess());

        sleepQuietly(200);
        JsonObject after = status();
        return buildResult("deep", true, before, after, trimmedProcesses, workingSetFreed, combinedBytes, steps, startNanos);
    }

    private static JsonObject runDeepCleanElevated(int flags) throws IOException {
        Path output = Files.createTempFile("kynex-memory-deep-", ".json");
        try {
            Files.deleteIfExists(output);
            Path javaw = resolveJavawExecutable();
            String classpath = resolveHelperClasspath();
            String parameters = quoteArg("-Dfile.encoding=UTF-8") + " "
                + quoteArg("-cp") + " " + quoteArg(classpath) + " "
                + WindowsMemory.class.getName() + " --deep-clean "
                + quoteArg(output.toAbsolutePath().toString()) + " " + flags;

            var info = new ShellExecuteInfoW();
            info.fMask = SEE_MASK_NOCLOSEPROCESS;
            info.lpVerb = new WString("runas");
            info.lpFile = new WString(javaw.toAbsolutePath().toString());
            info.lpParameters = new WString(parameters);
            info.nShow = SW_HIDE;

            if (!ShellApi.API.ShellExecuteExW(info)) {
                int code = Native.getLastError();
                if (code == ERROR_CANCELLED) {
                    throw new IOException("你取消了系统授权，所以没做深度清理");
                }
                throw new IOException("没能启动深度清理（错误码 " + code + "）");
            }
            if (info.hProcess != null) {
                try {
                    int waited = KernelApi.API.WaitForSingleObject(info.hProcess, 30_000);
                    if (waited != WAIT_OBJECT_0) {
                        throw new IOException("系统内存深度清理等待超时");
                    }
                } finally {
                    KernelApi.API.CloseHandle(info.hProcess);
                }
            }
            if (!Files.isRegularFile(output)) {
                throw new IOException("系统内存深度清理未返回结果");
            }
            JsonObject parsed = JsonFiles.JSON.fromJson(Files.readString(output, StandardCharsets.UTF_8), JsonObject.class);
            if (parsed == null) throw new IOException("系统内存深度清理结果无效");
            if (parsed.has("error")) throw new IOException(parsed.get("error").getAsString());
            return parsed;
        } finally {
            try { Files.deleteIfExists(output); } catch (IOException ignored) {}
        }
    }

    private static JsonObject buildResult(String mode, boolean elevated, JsonObject before, JsonObject after,
                                          int trimmedProcesses, long workingSetFreedBytes, long combinedBytes,
                                          List<String> steps, long startNanos) {
        long beforeAvailable = before.get("availableBytes").getAsLong();
        long afterAvailable = after.get("availableBytes").getAsLong();
        long beforeUsed = before.get("usedBytes").getAsLong();
        long afterUsed = after.get("usedBytes").getAsLong();
        long beforeCache = before.get("systemCacheBytes").getAsLong();
        long afterCache = after.get("systemCacheBytes").getAsLong();
        long beforeLauncher = before.get("launcherWorkingSetBytes").getAsLong();
        long afterLauncher = after.get("launcherWorkingSetBytes").getAsLong();

        long freedBytes = Math.max(0L, Math.max(afterAvailable - beforeAvailable, beforeUsed - afterUsed));
        long cacheFreedBytes = Math.max(0L, beforeCache - afterCache);
        long launcherFreedBytes = Math.max(0L, beforeLauncher - afterLauncher);
        long durationMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));

        var stepArray = new JsonArray();
        for (String step : steps) stepArray.add(step);

        var result = new JsonObject();
        result.addProperty("mode", mode);
        result.addProperty("elevated", elevated);
        result.add("before", before);
        result.add("after", after);
        result.addProperty("freedBytes", freedBytes);
        result.addProperty("workingSetFreedBytes", workingSetFreedBytes);
        result.addProperty("cacheFreedBytes", cacheFreedBytes);
        result.addProperty("combinedBytes", combinedBytes);
        result.addProperty("launcherFreedBytes", launcherFreedBytes);
        result.addProperty("trimmedProcesses", trimmedProcesses);
        result.add("appliedSteps", stepArray);
        result.addProperty("durationMs", durationMs);
        result.addProperty("timestamp", System.currentTimeMillis());
        return result;
    }

    private record TrimSummary(int trimmedProcesses, long workingSetFreedBytes) {}

    private static TrimSummary trimAllAccessibleProcesses() {
        int trimmed = 0;
        long totalWorkingSetFreed = 0L;
        long selfPid = ProcessHandle.current().pid();

        Pointer selfHandle = KernelApi.API.GetCurrentProcess();
        long selfBefore = queryWorkingSet(selfHandle);
        if (trimHandle(selfHandle)) {
            trimmed++;
            long selfAfter = queryWorkingSet(selfHandle);
            totalWorkingSetFreed += Math.max(0L, selfBefore - selfAfter);
        }

        Set<Integer> pids = collectAllProcessIds();
        for (int pid : pids) {
            if (pid <= 4 || pid == selfPid) continue;
            Pointer handle = KernelApi.API.OpenProcess(TRIM_ACCESS, false, pid);
            if (handle == null) continue;
            try {
                long beforeWs = queryWorkingSet(handle);
                if (trimHandle(handle)) {
                    trimmed++;
                    long afterWs = queryWorkingSet(handle);
                    totalWorkingSetFreed += Math.max(0L, beforeWs - afterWs);
                }
            } finally {
                KernelApi.API.CloseHandle(handle);
            }
        }
        return new TrimSummary(trimmed, totalWorkingSetFreed);
    }

    private static Set<Integer> collectAllProcessIds() {
        Set<Integer> pids = new LinkedHashSet<>();
        int[] buffer = new int[4096];
        var bytesReturned = new IntByReference();
        if (KernelApi.API.K32EnumProcesses(buffer, buffer.length * 4, bytesReturned)) {
            int count = Math.min(buffer.length, bytesReturned.getValue() / 4);
            for (int i = 0; i < count; i++) {
                if (buffer[i] > 4) pids.add(buffer[i]);
            }
        }
        ProcessHandle.allProcesses().forEach(proc -> {
            long pid = proc.pid();
            if (pid > 4 && pid <= Integer.MAX_VALUE) pids.add((int) pid);
        });
        return pids;
    }

    static boolean isElevated() {
        var tokenRef = new PointerByReference();
        if (!AdvapiApi.API.OpenProcessToken(KernelApi.API.GetCurrentProcess(), TOKEN_QUERY, tokenRef)) {
            return false;
        }
        Pointer token = tokenRef.getValue();
        if (token == null) return false;
        try {
            var buffer = new Memory(4);
            var returned = new IntByReference();
            if (!AdvapiApi.API.GetTokenInformation(token, TOKEN_ELEVATION_CLASS, buffer, 4, returned)) {
                return false;
            }
            return buffer.getInt(0) != 0;
        } finally {
            KernelApi.API.CloseHandle(token);
        }
    }

    private static void enableSystemMemoryPrivileges() {
        enablePrivilege("SeProfileSingleProcessPrivilege");
        enablePrivilege("SeIncreaseQuotaPrivilege");
        enablePrivilege("SeDebugPrivilege");
    }

    private static boolean enablePrivilege(String name) {
        var tokenRef = new PointerByReference();
        if (!AdvapiApi.API.OpenProcessToken(KernelApi.API.GetCurrentProcess(), TOKEN_ADJUST_PRIVILEGES | TOKEN_QUERY, tokenRef)) {
            return false;
        }
        Pointer token = tokenRef.getValue();
        if (token == null) return false;
        try {
            var luid = new Luid();
            if (!AdvapiApi.API.LookupPrivilegeValueW(null, new WString(name), luid)) {
                return false;
            }
            var privileges = new TokenPrivileges();
            privileges.PrivilegeCount = 1;
            privileges.LowPart = luid.LowPart;
            privileges.HighPart = luid.HighPart;
            privileges.Attributes = SE_PRIVILEGE_ENABLED;
            privileges.write();
            return AdvapiApi.API.AdjustTokenPrivileges(token, false, privileges, privileges.size(), null, null);
        } finally {
            KernelApi.API.CloseHandle(token);
        }
    }

    private static boolean sendMemoryListCommand(int command) {
        var buffer = new Memory(4);
        buffer.setInt(0, command);
        return NtApi.API.NtSetSystemInformation(SYSTEM_MEMORY_LIST_INFORMATION, buffer, 4) == 0;
    }

    private static boolean flushSystemFileCacheNt() {
        var info = new SystemFileCacheInformation();
        info.MinimumWorkingSet = new SizeT(-1L);
        info.MaximumWorkingSet = new SizeT(-1L);
        info.write();
        return NtApi.API.NtSetSystemInformation(SYSTEM_FILE_CACHE_INFORMATION, info.getPointer(), info.size()) == 0;
    }

    private static boolean flushRegistryCache() {
        return NtApi.API.NtSetSystemInformation(SYSTEM_REGISTRY_RECONCILIATION_INFORMATION, Pointer.NULL, 0) == 0;
    }

    private static long combinePhysicalMemory() {
        var info = new MemoryCombineInformationEx();
        info.write();
        int status = NtApi.API.NtSetSystemInformation(SYSTEM_COMBINE_PHYSICAL_MEMORY_INFORMATION, info.getPointer(), info.size());
        if (status != 0) return -1L;
        info.read();
        return Math.max(0L, info.PagesCombined.longValue());
    }

    private static long currentPageSize() {
        var perf = new PerformanceInformation();
        if (KernelApi.API.K32GetPerformanceInfo(perf, perf.size())) {
            return Math.max(4096L, perf.PageSize.longValue());
        }
        return 4096L;
    }

    private static Path resolveJavawExecutable() throws IOException {
        try {
            Path location = Path.of(WindowsMemory.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            Path appDir = Files.isRegularFile(location) ? location.getParent() : null;
            if (appDir != null && appDir.getParent() != null) {
                Path bundled = appDir.getParent().resolve("runtime/bin/javaw.exe");
                if (Files.isRegularFile(bundled)) return bundled;
            }
        } catch (Exception ignored) {
            // Fall through to java.home.
        }
        Path homeJavaw = Path.of(System.getProperty("java.home"), "bin/javaw.exe");
        if (Files.isRegularFile(homeJavaw)) return homeJavaw;
        Path homeJava = Path.of(System.getProperty("java.home"), "bin/java.exe");
        if (Files.isRegularFile(homeJava)) return homeJava;
        throw new IOException("找不到内置 Java 运行时，无法执行深度清理");
    }

    private static String resolveHelperClasspath() {
        try {
            Path location = Path.of(WindowsMemory.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (Files.isRegularFile(location) && location.getParent() != null) {
                Path appDir = location.getParent();
                Path jna = appDir.resolve("jna.jar");
                Path gson = appDir.resolve("gson.jar");
                if (Files.isRegularFile(jna) && Files.isRegularFile(gson)) {
                    return location + ";" + jna + ";" + gson;
                }
            }
        } catch (Exception ignored) {
            // Fall through to current JVM classpath.
        }
        return System.getProperty("java.class.path", "");
    }

    private static String quoteArg(String arg) {
        return "\"" + arg.replace("\"", "\\\"") + "\"";
    }

    static int flagsFromOptions(JsonObject options) {
        if (options == null || options.isEmpty()) return FLAG_ALL_DEEP;
        int flags = 0;
        if (flagOrDefault(options, "workingSets", true)) flags |= FLAG_WORKING_SETS;
        if (flagOrDefault(options, "modifiedList", true)) flags |= FLAG_MODIFIED_LIST;
        if (flagOrDefault(options, "standbyList", true)) flags |= FLAG_STANDBY_LIST;
        if (flagOrDefault(options, "systemFileCache", true)) flags |= FLAG_SYSTEM_FILE_CACHE;
        if (flagOrDefault(options, "combinePages", true)) flags |= FLAG_COMBINE_PAGES;
        return flags == 0 ? FLAG_ALL_DEEP : flags;
    }

    private static boolean flagOrDefault(JsonObject options, String key, boolean fallback) {
        if (!options.has(key) || !options.get(key).isJsonPrimitive()) return fallback;
        return options.get(key).getAsBoolean();
    }

    private static int parseFlags(String raw) {
        try {
            int parsed = Integer.parseInt(raw.trim());
            return parsed == 0 ? FLAG_ALL_DEEP : parsed;
        } catch (NumberFormatException invalid) {
            return FLAG_ALL_DEEP;
        }
    }

    private static long currentTreeWorkingSet() {
        long total = queryWorkingSet(KernelApi.API.GetCurrentProcess());
        List<ProcessHandle> children = ProcessHandle.current().descendants().toList();
        for (ProcessHandle child : children) {
            long pid = child.pid();
            if (pid <= 4 || pid > Integer.MAX_VALUE) continue;
            Pointer handle = KernelApi.API.OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, false, (int) pid);
            if (handle == null) continue;
            try {
                total += queryWorkingSet(handle);
            } finally {
                KernelApi.API.CloseHandle(handle);
            }
        }
        return total;
    }

    private static long queryWorkingSet(Pointer processHandle) {
        if (processHandle == null) return 0L;
        var counters = new ProcessMemoryCounters();
        if (!KernelApi.API.K32GetProcessMemoryInfo(processHandle, counters, counters.size())) {
            return 0L;
        }
        return Math.max(0L, counters.WorkingSetSize.longValue());
    }

    private static boolean trimHandle(Pointer processHandle) {
        if (processHandle == null) return false;
        boolean emptied = KernelApi.API.K32EmptyWorkingSet(processHandle);
        boolean resized = KernelApi.API.SetProcessWorkingSetSizeEx(processHandle, new SizeT(-1L), new SizeT(-1L), 0);
        return emptied || resized;
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    public static final class SizeT extends IntegerType {
        public SizeT() { this(0L); }
        public SizeT(long value) { super(Native.POINTER_SIZE, value, true); }
    }

    @Structure.FieldOrder({
        "dwLength", "dwMemoryLoad", "ullTotalPhys", "ullAvailPhys",
        "ullTotalPageFile", "ullAvailPageFile", "ullTotalVirtual", "ullAvailVirtual", "ullAvailExtendedVirtual"
    })
    public static class MemoryStatusEx extends Structure {
        public int dwLength = size();
        public int dwMemoryLoad;
        public long ullTotalPhys;
        public long ullAvailPhys;
        public long ullTotalPageFile;
        public long ullAvailPageFile;
        public long ullTotalVirtual;
        public long ullAvailVirtual;
        public long ullAvailExtendedVirtual;
    }

    @Structure.FieldOrder({
        "cb", "CommitTotal", "CommitLimit", "CommitPeak",
        "PhysicalTotal", "PhysicalAvailable", "SystemCache",
        "KernelTotal", "KernelPaged", "KernelNonpaged", "PageSize",
        "HandleCount", "ProcessCount", "ThreadCount"
    })
    public static class PerformanceInformation extends Structure {
        public int cb = size();
        public SizeT CommitTotal = new SizeT();
        public SizeT CommitLimit = new SizeT();
        public SizeT CommitPeak = new SizeT();
        public SizeT PhysicalTotal = new SizeT();
        public SizeT PhysicalAvailable = new SizeT();
        public SizeT SystemCache = new SizeT();
        public SizeT KernelTotal = new SizeT();
        public SizeT KernelPaged = new SizeT();
        public SizeT KernelNonpaged = new SizeT();
        public SizeT PageSize = new SizeT();
        public int HandleCount;
        public int ProcessCount;
        public int ThreadCount;
    }

    @Structure.FieldOrder({
        "cb", "PageFaultCount", "PeakWorkingSetSize", "WorkingSetSize",
        "QuotaPeakPagedPoolUsage", "QuotaPagedPoolUsage",
        "QuotaPeakNonPagedPoolUsage", "QuotaNonPagedPoolUsage",
        "PagefileUsage", "PeakPagefileUsage"
    })
    public static class ProcessMemoryCounters extends Structure {
        public int cb = size();
        public int PageFaultCount;
        public SizeT PeakWorkingSetSize = new SizeT();
        public SizeT WorkingSetSize = new SizeT();
        public SizeT QuotaPeakPagedPoolUsage = new SizeT();
        public SizeT QuotaPagedPoolUsage = new SizeT();
        public SizeT QuotaPeakNonPagedPoolUsage = new SizeT();
        public SizeT QuotaNonPagedPoolUsage = new SizeT();
        public SizeT PagefileUsage = new SizeT();
        public SizeT PeakPagefileUsage = new SizeT();
    }

    @Structure.FieldOrder({
        "CurrentSize", "PeakSize", "PageFaultCount",
        "MinimumWorkingSet", "MaximumWorkingSet",
        "CurrentSizeIncludingTransitionInPages", "PeakSizeIncludingTransitionInPages",
        "TransitionRePurposeCount", "Flags"
    })
    public static class SystemFileCacheInformation extends Structure {
        public SizeT CurrentSize = new SizeT();
        public SizeT PeakSize = new SizeT();
        public int PageFaultCount;
        public SizeT MinimumWorkingSet = new SizeT();
        public SizeT MaximumWorkingSet = new SizeT();
        public SizeT CurrentSizeIncludingTransitionInPages = new SizeT();
        public SizeT PeakSizeIncludingTransitionInPages = new SizeT();
        public int TransitionRePurposeCount;
        public int Flags;
    }

    @Structure.FieldOrder({"LowPart", "HighPart"})
    public static class Luid extends Structure {
        public int LowPart;
        public int HighPart;
    }

    @Structure.FieldOrder({"PrivilegeCount", "LowPart", "HighPart", "Attributes"})
    public static class TokenPrivileges extends Structure {
        public int PrivilegeCount;
        public int LowPart;
        public int HighPart;
        public int Attributes;
    }

    @Structure.FieldOrder({"Handle", "PagesCombined", "Flags"})
    public static class MemoryCombineInformationEx extends Structure {
        public Pointer Handle;
        public SizeT PagesCombined = new SizeT();
        public int Flags;
    }

    @Structure.FieldOrder({
        "cbSize", "fMask", "hwnd", "lpVerb", "lpFile", "lpParameters", "lpDirectory",
        "nShow", "hInstApp", "lpIDList", "lpClass", "hkeyClass", "dwHotKey", "hIconOrMonitor", "hProcess"
    })
    public static class ShellExecuteInfoW extends Structure {
        public int cbSize = size();
        public int fMask;
        public Pointer hwnd;
        public WString lpVerb;
        public WString lpFile;
        public WString lpParameters;
        public WString lpDirectory;
        public int nShow;
        public Pointer hInstApp;
        public Pointer lpIDList;
        public WString lpClass;
        public Pointer hkeyClass;
        public int dwHotKey;
        public Pointer hIconOrMonitor;
        public Pointer hProcess;
    }

    interface KernelApi extends StdCallLibrary {
        KernelApi API = Native.load("kernel32", KernelApi.class);
        boolean GlobalMemoryStatusEx(MemoryStatusEx buffer);
        boolean K32GetPerformanceInfo(PerformanceInformation info, int cb);
        boolean K32EnumProcesses(int[] processIds, int cb, IntByReference bytesReturned);
        Pointer GetCurrentProcess();
        Pointer OpenProcess(int desiredAccess, boolean inheritHandle, int processId);
        boolean CloseHandle(Pointer handle);
        boolean K32EmptyWorkingSet(Pointer process);
        boolean K32GetProcessMemoryInfo(Pointer process, ProcessMemoryCounters counters, int cb);
        boolean SetProcessWorkingSetSizeEx(Pointer process, SizeT minWorkingSetSize, SizeT maxWorkingSetSize, int flags);
        boolean SetSystemFileCacheSize(SizeT minimumFileCacheSize, SizeT maximumFileCacheSize, int flags);
        int WaitForSingleObject(Pointer handle, int milliseconds);
    }

    interface AdvapiApi extends StdCallLibrary {
        AdvapiApi API = Native.load("advapi32", AdvapiApi.class);
        boolean OpenProcessToken(Pointer processHandle, int desiredAccess, PointerByReference tokenHandle);
        boolean GetTokenInformation(Pointer tokenHandle, int tokenInformationClass, Pointer tokenInformation,
                                    int tokenInformationLength, IntByReference returnLength);
        boolean LookupPrivilegeValueW(WString lpSystemName, WString lpName, Luid lpLuid);
        boolean AdjustTokenPrivileges(Pointer tokenHandle, boolean disableAllPrivileges, TokenPrivileges newState,
                                      int bufferLength, Pointer previousState, Pointer returnLength);
    }

    interface NtApi extends StdCallLibrary {
        NtApi API = Native.load("ntdll", NtApi.class);
        int NtSetSystemInformation(int systemInformationClass, Pointer systemInformation, int systemInformationLength);
    }

    interface ShellApi extends StdCallLibrary {
        ShellApi API = Native.load("shell32", ShellApi.class);
        boolean ShellExecuteExW(ShellExecuteInfoW execInfo);
    }
}
