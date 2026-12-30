package com.trevorism.diagnostics

import io.micronaut.http.HttpRequest
import io.micronaut.http.annotation.ResponseFilter
import io.micronaut.http.annotation.ServerFilter
import org.slf4j.Logger
import org.slf4j.LoggerFactory

import javax.management.ObjectName
import java.lang.management.BufferPoolMXBean
import java.lang.management.ManagementFactory
import java.lang.management.MemoryPoolMXBean
import java.lang.management.MemoryType
import java.lang.management.MemoryUsage
import java.util.regex.Matcher

@ServerFilter("/**")
class MemoryReport {

    private static final Logger log = LoggerFactory.getLogger(MemoryReport)
    private static final ObjectName DIAGNOSTICS = new ObjectName("com.sun.management:type=DiagnosticCommand")

    @ResponseFilter
    void report(HttpRequest<?> request) {
        try {
            log.info("MEM ${request.methodName} ${request.path} ${snapshot()}")
        } catch (Exception e) {
            log.info("MEM unavailable: ${e}")
        }
    }

    static String snapshot() {
        MemoryUsage heap = ManagementFactory.memoryMXBean.heapMemoryUsage
        String afterGc = ManagementFactory.memoryPoolMXBeans
                .findAll { MemoryPoolMXBean pool -> pool.type == MemoryType.HEAP && pool.collectionUsage != null }
                .collect { MemoryPoolMXBean pool -> "${pool.name.replaceAll(/\s+/, '')}=${mb(pool.collectionUsage.used)}" }
                .join(' ')
        String buffers = ManagementFactory.getPlatformMXBeans(BufferPoolMXBean)
                .collect { BufferPoolMXBean pool -> "${pool.name}=${mb(pool.memoryUsed)}" }
                .join(' ')
        return "gae=${System.getenv('GAE_MEMORY_MB')} cpus=${Runtime.runtime.availableProcessors()} " +
                "rss=${procStatus('VmRSS')} hwm=${procStatus('VmHWM')} " +
                "heap=${mb(heap.used)}/${mb(heap.committed)}/${mb(heap.max)} afterGc[${afterGc}] ${buffers} " +
                "threads=${ManagementFactory.threadMXBean.threadCount} " +
                "classes=${ManagementFactory.classLoadingMXBean.loadedClassCount} nmt[${nativeMemory()}]"
    }

    static String nativeMemory() {
        String summary = ManagementFactory.platformMBeanServer.invoke(DIAGNOSTICS, "vmNativeMemory",
                [["summary", "scale=MB"] as String[]] as Object[], [String[].name] as String[]) as String
        return summary.readLines().findResults { String line ->
            Matcher total = line =~ /^Total: reserved=\d+MB, committed=(\d+)MB/
            if (total.find()) {
                return "Total=${total.group(1)}".toString()
            }
            Matcher category = line =~ /^-\s+(.+?) \(reserved=\d+MB, committed=(\d+)MB/
            return category.find() ? "${category.group(1).replaceAll(/\s+/, '')}=${category.group(2)}".toString() : null
        }.join(' ')
    }

    static String procStatus(String field) {
        File status = new File("/proc/self/status")
        if (!status.exists()) {
            return "n/a"
        }
        String line = status.readLines().find { String candidate -> candidate.startsWith("${field}:") }
        return line ? "${(line.replaceAll(/\D+/, '') as long).intdiv(1024)}" : "n/a"
    }

    static long mb(long bytes) {
        return bytes < 0 ? -1 : bytes.intdiv(1024 * 1024) as long
    }
}
