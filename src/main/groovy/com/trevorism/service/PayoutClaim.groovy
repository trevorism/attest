package com.trevorism.service

import groovy.transform.TypeChecked

import java.util.regex.Matcher
import java.util.regex.Pattern

@TypeChecked
class PayoutClaim {

    static final String VERSION = "trevorism-bounty-claim/v1"
    static final List<String> FIELDS = ["contribution", "network", "address", "signature", "key"]

    private static final Pattern FIELD_LINE = ~/^([a-z]+)\s*:\s*(\S+)$/

    final String contribution
    final String network
    final String address
    final String signature
    final String key

    private PayoutClaim(Map<String, String> fields) {
        this.contribution = fields.contribution
        this.network = fields.network
        this.address = fields.address
        this.signature = fields.signature
        this.key = fields.key
    }

    static String messageFor(String network, String contribution) {
        return "${VERSION} ${network} ${contribution}".toString()
    }

    static PayoutClaim parse(String body) {
        List<String> lines = (body ?: "").readLines()
                .collect { String line -> line.trim() }
                .findAll { String line -> line && !line.startsWith("```") }
        int start = lines.indexOf(VERSION)
        if (start < 0) {
            throw new IllegalArgumentException("it does not contain a ${VERSION} line")
        }
        Map<String, String> fields = [:]
        for (String line : lines.subList(start + 1, lines.size())) {
            Matcher field = FIELD_LINE.matcher(line)
            if (!field.matches()) {
                break
            }
            String name = field.group(1)
            if (fields.containsKey(name)) {
                throw new IllegalArgumentException("it gives ${name} more than once")
            }
            fields[name] = field.group(2)
        }
        List<String> missing = FIELDS.findAll { String name -> !fields[name] }
        if (missing) {
            throw new IllegalArgumentException("it is missing ${missing.join(', ')}")
        }
        return new PayoutClaim(fields)
    }
}
