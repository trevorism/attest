package com.trevorism.service

import groovy.transform.TypeChecked
import io.micronaut.scheduling.TaskExecutors
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.slf4j.Logger
import org.slf4j.LoggerFactory

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService

@Singleton
@TypeChecked
class ClaimReminders {

    private static final Logger log = LoggerFactory.getLogger(ClaimReminders)

    private final DocketClient docket
    private final ExecutorService executor
    private final Set<String> asked = ConcurrentHashMap.newKeySet()

    ClaimReminders(DocketClient docket, @Named(TaskExecutors.IO) ExecutorService executor) {
        this.docket = docket
        this.executor = executor
    }

    void remind(String itemId, String networkName) {
        String key = "${networkName}:${itemId}".toString()
        if (!asked.add(key)) {
            return
        }
        try {
            executor.execute { ask(itemId, networkName, key) }
        } catch (Exception e) {
            asked.remove(key)
            log.warn("Could not schedule a claim reminder for work item {} on {}: {}", itemId, networkName, e.message)
        }
    }

    private void ask(String itemId, String networkName, String key) {
        try {
            log.info("Claim reminder for work item {} on {}: {}", itemId, networkName,
                    docket.remind(itemId, networkName).describe())
        } catch (Exception e) {
            asked.remove(key)
            log.warn("Could not ask docket to remind the solver of work item {} on {}: {}", itemId, networkName, e.message)
        }
    }
}
