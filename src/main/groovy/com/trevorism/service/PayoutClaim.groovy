package com.trevorism.service

import groovy.transform.TypeChecked

import java.util.regex.Matcher
import java.util.regex.Pattern

@TypeChecked
class PayoutClaim {

    static final String EXAMPLE = "payout: addr1..."

    private static final Pattern PAYOUT_LINE =
            ~/^(?i:(?:bounty\s+)?payout(?:\s+address)?)(?:\s*:\s*|\s+)(addr(?:_test)?1[02-9ac-hj-np-z]+)[.,;!]?$/
    private static final Pattern MARKUP = ~/[`*]/
    private static final Pattern LIST_OR_QUOTE = ~/^[\s>+-]+/

    final String address

    private PayoutClaim(String address) {
        this.address = address
    }

    static PayoutClaim parse(String body) {
        Set<String> addresses = new LinkedHashSet<>()
        for (String line : (body ?: "").readLines()) {
            String plain = line.replaceAll(MARKUP, "").replaceFirst(LIST_OR_QUOTE, "").trim()
            Matcher payout = PAYOUT_LINE.matcher(plain)
            if (payout.matches()) {
                addresses << payout.group(1)
            }
        }
        if (!addresses) {
            throw new IllegalArgumentException("it has no payout line, such as '${EXAMPLE}'")
        }
        if (addresses.size() > 1) {
            throw new IllegalArgumentException("it names more than one payout address")
        }
        return new PayoutClaim(addresses.first())
    }
}
