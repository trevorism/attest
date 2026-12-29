package com.trevorism.service

import com.bloxbean.cardano.client.api.model.Amount
import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.common.model.Networks
import com.bloxbean.cardano.client.util.HexUtil
import com.trevorism.contract.AttestationDatumCodec
import com.trevorism.contract.AttestationPayload
import com.trevorism.contract.FeedBootstrapContext
import com.trevorism.contract.OracleContract
import com.trevorism.contract.OracleRetireContext
import com.trevorism.contract.OracleTransactionBuilder
import com.trevorism.contract.OracleUpdateContext
import com.trevorism.model.BootstrapRequest
import com.trevorism.model.LiveFeed
import com.trevorism.model.OracleScript
import com.trevorism.model.PublishRequest
import com.trevorism.model.RetireRequest
import com.trevorism.model.UnsignedTransaction
import com.trevorism.model.UtxoReference
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class OracleServiceTest {

    static final String PUBLISHER_KEY_HASH = "9493315cd92eb5d8c4304e67b7e16ae36d61d34502694657811a2c8e"
    static final String OTHER_PUBLISHER = "32c728d3861e164cab28cb8f006448139c8f1740ffb8e7aa9e5232dc"
    static final String PUBLISHER_ADDRESS =
            "addr_test1qz2fxv2umyhttkxyxp8x0dlpdt3k6cwng5pxj3jhsydzer3jcu5d8ps7zex2k2xt3uqxgjqnnj83ws8lhrn648jjxtwq2ytjqp"
    static final String FEED_ID = "testsuite:acceptance"
    static final String CONTRIBUTOR = "github:trevorism"
    static final long NOW = 1767139200000L

    static AttestationPayload payload(long observedAt = NOW) {
        return new AttestationPayload(
                feedId: FEED_ID,
                subjectHex: "1f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c2",
                result: "pass",
                observedAt: observedAt,
                nonceHex: "0102030405060708")
    }

    static AttestationPayload attested(long observedAt = NOW) {
        AttestationPayload resolved = payload(observedAt)
        resolved.payeeAddress = PUBLISHER_ADDRESS
        return resolved
    }

    static class StubRegistry extends ContributorRegistry {
        Map<String, String> registered = [(CONTRIBUTOR): PUBLISHER_ADDRESS]

        StubRegistry() {
            super(null, null)
        }

        List<String> askedFor = []

        @Override
        String cardanoAddressOf(String contributorId, String networkName) {
            askedFor << ContributorRegistry.providerFor(networkName)
            String address = registered[contributorId]
            if (!address) {
                throw new IllegalArgumentException("No vendor is registered as ${contributorId}")
            }
            return address
        }
    }

    static Utxo oracleUtxo() {
        return Utxo.builder()
                .txHash("aa".repeat(32))
                .outputIndex(0)
                .address(new OracleContract(PUBLISHER_KEY_HASH).oracleAddress(Networks.preprod()))
                .amount([Amount.lovelace(BigInteger.valueOf(2_000_000L))])
                .inlineDatum(HexUtil.encodeHexString(
                        AttestationDatumCodec.serialize(AttestationDatumCodec.forPayload(attested(), 1L))))
                .build()
    }

    static Utxo fundingUtxo() {
        return Utxo.builder()
                .txHash("cc".repeat(32))
                .outputIndex(0)
                .address(PUBLISHER_ADDRESS)
                .amount([Amount.lovelace(BigInteger.valueOf(100_000_000L))])
                .build()
    }

    static UtxoReference reference(String txHash) {
        return new UtxoReference(txHash: txHash, outputIndex: 0)
    }

    static class RecordingBuilder extends OracleTransactionBuilder {
        FeedBootstrapContext bootstrap
        OracleUpdateContext update
        OracleRetireContext retire

        RecordingBuilder(OracleContract contract) {
            super(contract)
        }

        @Override
        String prepareFeedBootstrap(String network, FeedBootstrapContext context) {
            this.bootstrap = context
            return "bootstrapcbor"
        }

        @Override
        String prepareUpdate(String network, OracleUpdateContext context) {
            this.update = context
            return "updatecbor"
        }

        @Override
        String prepareRetire(String network, OracleRetireContext context) {
            this.retire = context
            return "retirecbor"
        }
    }

    static class StubResolver extends UtxoResolver {
        Map<String, Utxo> known = [:]
        List<Utxo> selectable = []

        @Override
        Utxo resolve(Network network, String role, UtxoReference reference) {
            Utxo found = known[reference?.txHash]
            if (!found) {
                throw new IllegalArgumentException("No such ${role} utxo on this network: ${reference?.describe()}")
            }
            return found
        }

        List<Utxo> atAddress = []

        @Override
        List<Utxo> outputsAt(Network network, String address) {
            return atAddress
        }

        @Override
        List<Utxo> selectFunding(Network network, String address, BigInteger target = FUNDING_TARGET_LOVELACE) {
            if (!selectable) {
                throw new IllegalArgumentException("This address cannot cover the fee and collateral: ${address}")
            }
            return selectable
        }
    }

    static class TestService extends OracleService {
        RecordingBuilder builder
        StubRegistry registry

        TestService(UtxoResolver resolver, String configuredPublisher = PUBLISHER_KEY_HASH) {
            this(resolver, new StubRegistry(), configuredPublisher)
        }

        private TestService(UtxoResolver resolver, StubRegistry registry, String configuredPublisher) {
            super(resolver, registry, configuredPublisher, ValidityWindow.DEFAULT_MAX_OBSERVATION_AGE_MILLIS)
            this.registry = registry
        }

        @Override
        protected OracleTransactionBuilder builderFor(String publisherKeyHash) {
            builder = new RecordingBuilder(contractFor(publisherKeyHash))
            return builder
        }

        @Override
        protected long now() {
            return NOW
        }
    }

    static StubResolver resolverWith(Map<String, Utxo> utxos) {
        StubResolver resolver = new StubResolver()
        resolver.known = utxos
        return resolver
    }

    @Test
    void describeFallsBackToTheConfiguredPublisher() {
        OracleScript script = new TestService(new StubResolver()).describe("preprod", null)

        assertEquals(PUBLISHER_KEY_HASH, script.publisherKeyHash)
        assertEquals(new OracleContract(PUBLISHER_KEY_HASH).feedPolicyId, script.feedPolicyId)
        assertTrue(script.oracleAddress.startsWith("addr_test1"))
    }

    @Test
    void describeHonoursAPublisherNamedInTheRequest() {
        OracleScript script = new TestService(new StubResolver()).describe("preprod", OTHER_PUBLISHER)

        assertEquals(OTHER_PUBLISHER, script.publisherKeyHash)
        assertTrue(script.feedPolicyId != new OracleContract(PUBLISHER_KEY_HASH).feedPolicyId)
    }

    @Test
    void withNoPublisherAnywhereTheRequestIsRefusedWithAnExplanation() {
        OracleService service = new TestService(new StubResolver(), "")

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            service.describe("preprod", null)
        }
        assertTrue(thrown.message.contains("no publisher configured"), thrown.message)
    }

    @Test
    void bootstrapResolvesItsFundingAndPassesThePayloadThrough() {
        TestService service = new TestService(resolverWith([("cc".repeat(32)): fundingUtxo()]))

        UnsignedTransaction unsigned = service.prepareBootstrap(new BootstrapRequest(
                network: "preprod",
                publisherAddress: PUBLISHER_ADDRESS,
                contributorId: CONTRIBUTOR,
                fundingUtxos: [reference("cc".repeat(32))],
                payload: payload()))

        assertEquals("bootstrapcbor", unsigned.cborHex)
        assertEquals(1, service.builder.bootstrap.fundingUtxos.size())
        assertEquals(FEED_ID, service.builder.bootstrap.payload.feedId)
    }

    @Test
    void bootstrapRefusesAnObservationFromTheFuture() {
        TestService service = new TestService(resolverWith([("cc".repeat(32)): fundingUtxo()]))

        assertThrows(IllegalArgumentException) {
            service.prepareBootstrap(new BootstrapRequest(
                    network: "preprod",
                    publisherAddress: PUBLISHER_ADDRESS,
                    contributorId: CONTRIBUTOR,
                    fundingUtxos: [reference("cc".repeat(32))],
                    payload: payload(NOW + 3_600_000L)))
        }
    }

    @Test
    void bootstrapRefusesARequestWithNoPayload() {
        TestService service = new TestService(resolverWith([("cc".repeat(32)): fundingUtxo()]))

        assertThrows(IllegalArgumentException) {
            service.prepareBootstrap(new BootstrapRequest(
                    network: "preprod",
                    publisherAddress: PUBLISHER_ADDRESS,
                    fundingUtxos: [reference("cc".repeat(32))]))
        }
    }

    @Test
    void publishBuildsAWindowThatContainsTheObservation() {
        TestService service = new TestService(
                resolverWith([("aa".repeat(32)): oracleUtxo(), ("cc".repeat(32)): fundingUtxo()]))

        UnsignedTransaction unsigned = service.preparePublish(new PublishRequest(
                network: "preprod",
                publisherAddress: PUBLISHER_ADDRESS,
                contributorId: CONTRIBUTOR,
                oracleUtxo: reference("aa".repeat(32)),
                fundingUtxos: [reference("cc".repeat(32))],
                payload: payload(NOW - 300_000L)))

        assertEquals("updatecbor", unsigned.cborHex)
        assertEquals(ValidityWindow.around(Networks.preprod(), NOW, NOW - 300_000L,
                ValidityWindow.DEFAULT_MAX_OBSERVATION_AGE_MILLIS).fromSlot,
                service.builder.update.validFromSlot)
    }

    @Test
    void publishAgainstAnUnknownOutputIsRefused() {
        TestService service = new TestService(resolverWith([("cc".repeat(32)): fundingUtxo()]))

        assertThrows(IllegalArgumentException) {
            service.preparePublish(new PublishRequest(
                    network: "preprod",
                    publisherAddress: PUBLISHER_ADDRESS,
                    contributorId: CONTRIBUTOR,
                    oracleUtxo: reference("aa".repeat(32)),
                    fundingUtxos: [reference("cc".repeat(32))],
                    payload: payload()))
        }
    }

    @Test
    void retireResolvesTheFeedOutputAndItsFunding() {
        TestService service = new TestService(
                resolverWith([("aa".repeat(32)): oracleUtxo(), ("cc".repeat(32)): fundingUtxo()]))

        UnsignedTransaction unsigned = service.prepareRetire(new RetireRequest(
                network: "preprod",
                publisherAddress: PUBLISHER_ADDRESS,
                oracleUtxo: reference("aa".repeat(32)),
                fundingUtxos: [reference("cc".repeat(32))]))

        assertEquals("retirecbor", unsigned.cborHex)
        assertEquals(oracleUtxo().txHash, service.builder.retire.oracleUtxo.txHash)
        assertEquals(1, service.builder.retire.fundingUtxos.size())
    }

    @Test
    void aPublishWithNoFundingNamedPicksOutputsFromThePublisherAddress() {
        StubResolver resolver = resolverWith([("aa".repeat(32)): oracleUtxo()])
        resolver.selectable = [fundingUtxo()]
        TestService service = new TestService(resolver)

        service.preparePublish(new PublishRequest(
                network: "preprod",
                publisherAddress: PUBLISHER_ADDRESS,
                contributorId: CONTRIBUTOR,
                oracleUtxo: reference("aa".repeat(32)),
                payload: payload()))

        assertEquals(1, service.builder.update.fundingUtxos.size())
        assertEquals(fundingUtxo().txHash, service.builder.update.fundingUtxos[0].txHash)
    }

    @Test
    void aPublisherWithNothingToSpendIsRefused() {
        TestService service = new TestService(resolverWith([("aa".repeat(32)): oracleUtxo()]))

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            service.preparePublish(new PublishRequest(
                    network: "preprod",
                    publisherAddress: PUBLISHER_ADDRESS,
                    contributorId: CONTRIBUTOR,
                    oracleUtxo: reference("aa".repeat(32)),
                    payload: payload()))
        }
        assertTrue(thrown.message.contains("cannot cover the fee"), thrown.message)
    }

    @Test
    void publishTakesThePayeeFromTheContributorRegistry() {
        StubResolver resolver = resolverWith([("aa".repeat(32)): oracleUtxo()])
        resolver.selectable = [fundingUtxo()]
        TestService service = new TestService(resolver)

        service.preparePublish(new PublishRequest(
                network: "preprod",
                publisherAddress: PUBLISHER_ADDRESS,
                contributorId: CONTRIBUTOR,
                oracleUtxo: reference("aa".repeat(32)),
                payload: payload()))

        assertEquals(PUBLISHER_ADDRESS, service.builder.update.payload.payeeAddress)
    }

    @Test
    void bootstrapTakesThePayeeFromTheContributorRegistry() {
        TestService service = new TestService(resolverWith([("cc".repeat(32)): fundingUtxo()]))

        service.prepareBootstrap(new BootstrapRequest(
                network: "preprod",
                publisherAddress: PUBLISHER_ADDRESS,
                contributorId: CONTRIBUTOR,
                fundingUtxos: [reference("cc".repeat(32))],
                payload: payload()))

        assertEquals(PUBLISHER_ADDRESS, service.builder.bootstrap.payload.payeeAddress)
    }

    @Test
    void anAttestationMayNotNameItsOwnPayeeAddress() {
        StubResolver resolver = resolverWith([("aa".repeat(32)): oracleUtxo()])
        resolver.selectable = [fundingUtxo()]
        TestService service = new TestService(resolver)

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            service.preparePublish(new PublishRequest(
                    network: "preprod",
                    publisherAddress: PUBLISHER_ADDRESS,
                    contributorId: CONTRIBUTOR,
                    oracleUtxo: reference("aa".repeat(32)),
                    payload: attested()))
        }
        assertTrue(thrown.message.contains("names its payee by contributorId"), thrown.message)
    }

    @Test
    void anUnregisteredContributorCannotBePaid() {
        StubResolver resolver = resolverWith([("aa".repeat(32)): oracleUtxo()])
        resolver.selectable = [fundingUtxo()]
        TestService service = new TestService(resolver)

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            service.preparePublish(new PublishRequest(
                    network: "preprod",
                    publisherAddress: PUBLISHER_ADDRESS,
                    contributorId: "github:stranger",
                    oracleUtxo: reference("aa".repeat(32)),
                    payload: payload()))
        }
        assertTrue(thrown.message.contains("No vendor is registered as github:stranger"), thrown.message)
    }

    @Test
    void aPublishWithNoContributorIsRefused() {
        StubResolver resolver = resolverWith([("aa".repeat(32)): oracleUtxo()])
        resolver.selectable = [fundingUtxo()]
        TestService service = new TestService(resolver)

        assertThrows(IllegalArgumentException) {
            service.preparePublish(new PublishRequest(
                    network: "preprod",
                    publisherAddress: PUBLISHER_ADDRESS,
                    oracleUtxo: reference("aa".repeat(32)),
                    payload: payload()))
        }
    }

    @Test
    void anUnregisteredContributorIsRefusedBeforeAnythingIsLookedUpOnChain() {
        TestService service = new TestService(new StubResolver())

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            service.preparePublish(new PublishRequest(
                    network: "preprod",
                    publisherAddress: PUBLISHER_ADDRESS,
                    contributorId: "github:stranger",
                    oracleUtxo: reference("aa".repeat(32)),
                    payload: payload()))
        }
        assertTrue(thrown.message.contains("No vendor is registered as github:stranger"), thrown.message)
    }

    @Test
    void bootstrapRefusesAnUnregisteredContributorBeforeSelectingFunding() {
        TestService service = new TestService(new StubResolver())

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            service.prepareBootstrap(new BootstrapRequest(
                    network: "preprod",
                    publisherAddress: PUBLISHER_ADDRESS,
                    contributorId: "github:stranger",
                    payload: payload()))
        }
        assertTrue(thrown.message.contains("No vendor is registered as github:stranger"), thrown.message)
    }

    @Test
    void thePayeeIsLookedUpUnderTheNetworkQualifiedProvider() {
        StubResolver resolver = resolverWith([("aa".repeat(32)): oracleUtxo()])
        resolver.selectable = [fundingUtxo()]
        TestService service = new TestService(resolver)

        service.preparePublish(new PublishRequest(
                network: "preprod",
                publisherAddress: PUBLISHER_ADDRESS,
                contributorId: CONTRIBUTOR,
                oracleUtxo: reference("aa".repeat(32)),
                payload: payload()))

        assertEquals(["cardano-preprod"], service.registry.askedFor)
    }

    @Test
    void anUnknownNetworkIsRefused() {
        TestService service = new TestService(new StubResolver())

        assertThrows(IllegalArgumentException) { service.describe("testnet-3", null) }
    }

    static Utxo feedUtxo(String feedId, long sequence, String txHash = "ab".repeat(32)) {
        OracleContract contract = new OracleContract(PUBLISHER_KEY_HASH)
        AttestationPayload forFeed = attested()
        forFeed.feedId = feedId
        String unit = contract.feedPolicyId + HexUtil.encodeHexString(feedId.getBytes("UTF-8"))
        return Utxo.builder()
                .txHash(txHash)
                .outputIndex(0)
                .address(contract.oracleAddress(Networks.preprod()))
                .amount([Amount.lovelace(BigInteger.valueOf(2_000_000L)), new Amount(unit, BigInteger.ONE)])
                .inlineDatum(HexUtil.encodeHexString(
                        AttestationDatumCodec.serialize(AttestationDatumCodec.forPayload(forFeed, sequence))))
                .build()
    }

    static TestService serviceHolding(List<Utxo> outputs) {
        StubResolver resolver = new StubResolver()
        resolver.atAddress = outputs
        return new TestService(resolver)
    }

    @Test
    void testListsAnOpenFeedWithWhereItIsAndWhatItLastSaid() {
        List<LiveFeed> feeds = serviceHolding([feedUtxo(FEED_ID, 4L)]).listFeeds("preprod", PUBLISHER_KEY_HASH)

        assertEquals(1, feeds.size())
        assertEquals(FEED_ID, feeds.first().feedName)
        assertEquals(new OracleContract(PUBLISHER_KEY_HASH).feedPolicyId, feeds.first().feedPolicyId)
        assertEquals(4L, feeds.first().sequence)
        assertEquals("1f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c2", feeds.first().subjectHex)
        assertEquals(NOW, feeds.first().observedAt)
        assertEquals("ab".repeat(32), feeds.first().utxo.txHash)
    }

    @Test
    void testSkipsAnOutputHoldingNoFeedTokenRatherThanCallingItAFeed() {
        assertTrue(serviceHolding([oracleUtxo()]).listFeeds("preprod", PUBLISHER_KEY_HASH).isEmpty())
    }

    @Test
    void testAnUndecodableOutputDoesNotTakeTheWholeListingDown() {
        Utxo junk = feedUtxo("junk:feed", 1L, "ff".repeat(32))
        junk.inlineDatum = "deadbeef"

        List<LiveFeed> feeds = serviceHolding([junk, feedUtxo(FEED_ID, 1L)]).listFeeds("preprod", PUBLISHER_KEY_HASH)

        assertEquals([FEED_ID], feeds.collect { LiveFeed feed -> feed.feedName })
    }

    @Test
    void testAnOutputWithNoDatumAtAllIsSkipped() {
        Utxo bare = feedUtxo(FEED_ID, 1L)
        bare.inlineDatum = null

        assertTrue(serviceHolding([bare]).listFeeds("preprod", PUBLISHER_KEY_HASH).isEmpty())
    }

    @Test
    void testFeedsComeBackInAStableOrder() {
        List<LiveFeed> feeds = serviceHolding([
                feedUtxo("zebra:feed", 1L, "11".repeat(32)),
                feedUtxo("alpha:feed", 1L, "22".repeat(32))]).listFeeds("preprod", PUBLISHER_KEY_HASH)

        assertEquals(["alpha:feed", "zebra:feed"], feeds.collect { LiveFeed feed -> feed.feedName })
    }

    @Test
    void testAnotherPublishersFeedsAreNotThisPublishersFeeds() {
        assertTrue(serviceHolding([feedUtxo(FEED_ID, 1L)]).listFeeds("preprod", OTHER_PUBLISHER).isEmpty())
    }

    @Test
    void testListingRequiresAKnownNetwork() {
        assertThrows(IllegalArgumentException) { serviceHolding([]).listFeeds("testnet-3", PUBLISHER_KEY_HASH) }
    }

    @Test
    void testInstructionsDoNotClaimThisDeploymentIsKeyless() {
        assertFalse(OracleService.SIGN_AND_SUBMIT.contains("never holds a key"))
        assertTrue(OracleService.SIGN_AND_SUBMIT.contains("/api/oracle/submit"))
        assertTrue(OracleService.SIGN_AND_SUBMIT.contains("/api/oracle/publisher"))
    }

    static final String CLAIMANT =
            "addr_test1qr9lzxr6amv5ll2wqn7nt2y7spgy0ju70cf85m3pd6cezrrg40525m97e4934s7jhlssyz54pdpcsarxt0cy3t66h67s3xy4cv"
    static final long THIRTY_DAYS = 30L * 86_400_000L

    static WorkAttestation work(Map overrides = [:]) {
        WorkAttestation answer = new WorkAttestation(network: "preprod", publisherAddress: PUBLISHER_ADDRESS,
                payload: payload(NOW - THIRTY_DAYS),
                payee: new VerifiedPayee(CLAIMANT, "https://github.com/trevorism/attest/pull/57#issuecomment-9", NOW),
                evidence: [contribution: "https://github.com/trevorism/attest/pull/57",
                           claim       : "https://github.com/trevorism/attest/pull/57#issuecomment-9"],
                oracleUtxo: reference("aa".repeat(32)))
        overrides.each { Object field, Object value -> answer[(String) field] = value }
        return answer
    }

    static TestService fundedService() {
        StubResolver resolver = resolverWith([("aa".repeat(32)): oracleUtxo()])
        resolver.selectable = [fundingUtxo()]
        return new TestService(resolver)
    }

    @Test
    void aWorkFeedOpensPayingTheClaimantWithoutConsultingTheContributorRegistry() {
        TestService service = fundedService()

        UnsignedTransaction unsigned = service.prepareWorkBootstrap(work())

        assertEquals("bootstrapcbor", unsigned.cborHex)
        assertEquals(CLAIMANT, service.builder.bootstrap.payload.payeeAddress)
        assertTrue(service.registry.askedFor.isEmpty())
        assertEquals("https://github.com/trevorism/attest/pull/57#issuecomment-9", service.builder.bootstrap.evidence.claim)
        assertEquals(1, service.builder.bootstrap.fundingUtxos.size())
    }

    @Test
    void workHasNoObservationAgeLimitThoughASuiteObservationThatOldIsRefused() {
        TestService service = fundedService()

        service.prepareWorkBootstrap(work())
        assertEquals(NOW - THIRTY_DAYS, service.builder.bootstrap.payload.observedAt)

        assertThrows(IllegalArgumentException) {
            service.prepareBootstrap(new BootstrapRequest(network: "preprod", publisherAddress: PUBLISHER_ADDRESS,
                    contributorId: CONTRIBUTOR, fundingUtxos: [reference("aa".repeat(32))], payload: payload(NOW - THIRTY_DAYS)))
        }
    }

    @Test
    void aWorkUpdateSpendsTheFeedWithAWindowReachingBackToTheResolution() {
        TestService service = fundedService()

        UnsignedTransaction unsigned = service.prepareWorkPublish(work())

        assertEquals("updatecbor", unsigned.cborHex)
        assertEquals(CLAIMANT, service.builder.update.payload.payeeAddress)
        assertEquals("aa".repeat(32), service.builder.update.oracleUtxo.txHash)
        assertEquals(ValidityWindow.around(Networks.preprod(), NOW, NOW - THIRTY_DAYS,
                OracleService.NO_OBSERVATION_AGE_LIMIT).fromSlot, service.builder.update.validFromSlot)
        assertTrue(service.builder.update.validFromSlot < service.builder.update.validToSlot)
        assertEquals("https://github.com/trevorism/attest/pull/57", service.builder.update.evidence.contribution)
    }

    @Test
    void aWorkResolutionFromTheFutureIsStillRefused() {
        assertThrows(IllegalArgumentException) { fundedService().prepareWorkBootstrap(work(payload: payload(NOW + 3_600_000L))) }
    }

    @Test
    void aWorkAttestationWithoutAVerifiedPayeeIsRefused() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            fundedService().prepareWorkBootstrap(work(payee: null))
        }
        assertTrue(thrown.message.contains("payout claim"), thrown.message)
    }

    @Test
    void aClaimantOnAnotherNetworkCannotBePaid() {
        VerifiedPayee mainnet = new VerifiedPayee("addr1q9lzxr6amv5ll2wqn7nt2y7spgy0ju70cf85m3pd6cezrrg40525m97e4934s7jhlssyz54pdpcsarxt0cy3t66h67s3qkm3g6",
                "https://github.com/trevorism/attest/pull/57#issuecomment-9", NOW)

        assertThrows(IllegalArgumentException) { fundedService().prepareWorkBootstrap(work(payee: mainnet)) }
    }
}
