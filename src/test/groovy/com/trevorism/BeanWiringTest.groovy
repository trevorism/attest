package com.trevorism

import com.trevorism.controller.OracleController
import com.trevorism.service.ClaimReminders
import com.trevorism.micronaut.TrevorismSecurityRule
import io.micronaut.context.ApplicationContext
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertTrue

class BeanWiringTest {

    @Test
    void theOracleControllerAndEverythingUnderItResolve() {
        withContext { ApplicationContext context ->
            assertTrue(context.getBean(OracleController) != null)
            assertTrue(context.getBean(ClaimReminders) != null)
        }
    }

    @Test
    void theSecurityRuleIsPresentSoThatSecureIsNotADecoration() {
        withContext { ApplicationContext context ->
            assertTrue(context.findBean(TrevorismSecurityRule).present,
                    "without this bean every annotated route would still be public")
        }
    }

    private static void withContext(Closure work) {
        ApplicationContext context = ApplicationContext.run()
        try {
            work.call(context)
        } finally {
            context.close()
        }
    }
}
