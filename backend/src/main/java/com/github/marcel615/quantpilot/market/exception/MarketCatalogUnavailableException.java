package com.github.marcel615.quantpilot.market.exception;

import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;

public final class MarketCatalogUnavailableException extends BusinessException {
    public MarketCatalogUnavailableException() {
        super(ErrorCode.MARKET_CATALOG_UNAVAILABLE);
    }

    public MarketCatalogUnavailableException(Throwable cause) {
        super(ErrorCode.MARKET_CATALOG_UNAVAILABLE, cause);
    }
}
