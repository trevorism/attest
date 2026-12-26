package com.trevorism.controller

import com.trevorism.model.BootstrapRequest
import com.trevorism.model.ErrorResponse
import com.trevorism.model.OracleScript
import com.trevorism.model.PublishRequest
import com.trevorism.model.RetireRequest
import com.trevorism.model.SubmitRequest
import com.trevorism.model.SubmittedTransaction
import com.trevorism.model.UnsignedTransaction
import com.trevorism.service.OracleService
import com.trevorism.service.OracleServiceTest
import com.trevorism.service.TransactionSubmitter
import com.trevorism.service.UtxoResolver
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpResponse
import io.micronaut.http.HttpStatus
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertTrue

class OracleControllerTest {

    static final String PUBLISHER_KEY_HASH = "9493315cd92eb5d8c4304e67b7e16ae36d61d34502694657811a2c8e"

    static class StubService extends OracleService {
        StubService() {
            super(new UtxoResolver(), new OracleServiceTest.StubRegistry(), PUBLISHER_KEY_HASH)
        }

        @Override
        UnsignedTransaction prepareBootstrap(BootstrapRequest request) {
            return new UnsignedTransaction("bootstrapcbor", request.network, "sign it")
        }

        @Override
        UnsignedTransaction preparePublish(PublishRequest request) {
            return new UnsignedTransaction("publishcbor", request.network, "sign it")
        }

        @Override
        UnsignedTransaction prepareRetire(RetireRequest request) {
            return new UnsignedTransaction("retirecbor", request.network, "sign it")
        }
    }

    static class StubSubmitter extends TransactionSubmitter {
        StubSubmitter() {
            super(new OracleService(new UtxoResolver(), new OracleServiceTest.StubRegistry(), PUBLISHER_KEY_HASH))
        }

        @Override
        SubmittedTransaction submit(SubmitRequest request) {
            return new SubmittedTransaction("txid", request.network, true, null)
        }
    }

    private final OracleController controller = new OracleController(new StubService(), new StubSubmitter())

    @Test
    void scriptReportsTheConfiguredPublishersOracle() {
        OracleScript script = controller.script("preprod", null)

        assertEquals(PUBLISHER_KEY_HASH, script.publisherKeyHash)
        assertTrue(script.oracleAddress.startsWith("addr_test1"))
        assertTrue(script.feedPolicyId.length() == 56)
    }

    @Test
    void bootstrapReturnsCborToSign() {
        assertEquals("bootstrapcbor", controller.bootstrap(new BootstrapRequest(network: "preprod")).cborHex)
    }

    @Test
    void publishReturnsCborToSign() {
        assertEquals("publishcbor", controller.publish(new PublishRequest(network: "preprod")).cborHex)
    }

    @Test
    void retireReturnsCborToSign() {
        assertEquals("retirecbor", controller.retire(new RetireRequest(network: "preprod")).cborHex)
    }

    @Test
    void submitReportsTheTransactionId() {
        assertEquals("txid", controller.submit(new SubmitRequest(network: "preprod")).transactionId)
    }

    @Test
    void aBadRequestCarriesTheReasonBack() {
        HttpResponse<ErrorResponse> response = new InvalidRequestHandler()
                .handle(HttpRequest.GET("/api/oracle/script"), new IllegalArgumentException("no such network"))

        assertEquals(HttpStatus.BAD_REQUEST, response.status)
        assertEquals("no such network", response.body().message)
    }

    @Test
    void anUnbuildableTransactionIsUnprocessableRatherThanAnError() {
        HttpResponse<ErrorResponse> response = new UnbuildableTransactionHandler()
                .handle(HttpRequest.POST("/api/oracle/publish", ""), new IllegalStateException("the validator rejects this transaction"))

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, response.status)
        assertTrue(response.body().message.contains("validator rejects"))
    }
}
