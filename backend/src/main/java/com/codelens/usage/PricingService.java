package com.codelens.usage;

import com.codelens.common.config.CodeLensProperties;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Turns token counts into dollars using the prices in codelens.pricing. Models without a price (local ones) cost 0. */
@Service
public class PricingService {

    private final Map<String, CodeLensProperties.Pricing.ModelPrice> prices = new HashMap<>();

    @org.springframework.beans.factory.annotation.Autowired
    public PricingService(CodeLensProperties props) {
        this(props.pricing().models());
    }

    PricingService(java.util.List<CodeLensProperties.Pricing.ModelPrice> models) {
        for (CodeLensProperties.Pricing.ModelPrice p : models) {
            if (p.model() != null) {
                prices.put(p.model(), p);
            }
        }
    }

    public double cost(String model, int inputTokens, int outputTokens) {
        CodeLensProperties.Pricing.ModelPrice p = model == null ? null : prices.get(model);
        if (p == null) {
            return 0.0;
        }
        double usd = (inputTokens * p.inputPerMillion() + outputTokens * p.outputPerMillion()) / 1_000_000.0;
        return Math.round(usd * 1_000_000.0) / 1_000_000.0; // the ledger column keeps 6 decimals
    }
}