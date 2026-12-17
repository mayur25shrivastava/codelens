package com.codelens.usage;

import static org.assertj.core.api.Assertions.assertThat;

import com.codelens.common.config.CodeLensProperties.Pricing.ModelPrice;
import java.util.List;
import org.junit.jupiter.api.Test;

class PricingServiceTest {

    private final PricingService pricing = new PricingService(List.of(new ModelPrice("big-model", 3.0, 15.0)));

    @Test
    void pricesTokensPerMillion() {
        assertThat(pricing.cost("big-model", 1000, 500)).isEqualTo(0.0105); // (3000 + 7500) / 1e6
        assertThat(pricing.cost("big-model", 0, 0)).isZero();
    }

    @Test
    void unknownOrLocalModelsAreFree() {
        assertThat(pricing.cost("llama3.1", 5000, 5000)).isZero();
        assertThat(pricing.cost(null, 5, 5)).isZero();
        assertThat(new PricingService(List.of()).cost("big-model", 100, 100)).isZero();
    }
}
