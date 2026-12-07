package de.hf.myfinance.marketdata;

import de.hf.framework.audit.AuditService;
import de.hf.myfinance.marketdata.importhandler.AlphavantageHandler;
import de.hf.myfinance.marketdata.webtools.MockWebRequestImpl;
import de.hf.myfinance.restmodel.AdditionalMaps;
import de.hf.myfinance.restmodel.Instrument;
import de.hf.myfinance.restmodel.InstrumentType;
import de.hf.myfinance.restmodel.SecurityMetrics;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.LocalDate;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MockWebRequestImplTest {

    @Test
    void getLastQuarterEnd_returnsLatestQuarterEndNotInFuture() {
        assertEquals(LocalDate.of(2025, 12, 31), MockWebRequestImpl.getLastQuarterEnd(LocalDate.of(2026, 1, 1)));
        assertEquals(LocalDate.of(2025, 12, 31), MockWebRequestImpl.getLastQuarterEnd(LocalDate.of(2026, 3, 30)));
        assertEquals(LocalDate.of(2026, 3, 31), MockWebRequestImpl.getLastQuarterEnd(LocalDate.of(2026, 3, 31)));
        assertEquals(LocalDate.of(2026, 3, 31), MockWebRequestImpl.getLastQuarterEnd(LocalDate.of(2026, 6, 29)));
        assertEquals(LocalDate.of(2026, 6, 30), MockWebRequestImpl.getLastQuarterEnd(LocalDate.of(2026, 6, 30)));
        assertEquals(LocalDate.of(2026, 6, 30), MockWebRequestImpl.getLastQuarterEnd(LocalDate.of(2026, 9, 29)));
        assertEquals(LocalDate.of(2026, 9, 30), MockWebRequestImpl.getLastQuarterEnd(LocalDate.of(2026, 9, 30)));
        assertEquals(LocalDate.of(2026, 9, 30), MockWebRequestImpl.getLastQuarterEnd(LocalDate.of(2026, 12, 7)));
        assertEquals(LocalDate.of(2026, 12, 31), MockWebRequestImpl.getLastQuarterEnd(LocalDate.of(2026, 12, 31)));
    }

    @Test
    void alphavantageHandler_withMockWebRequest_returnsValidMetricsForAnySymbol() {
        var mockWebRequest = new MockWebRequestImpl();
        var auditService = Mockito.mock(AuditService.class);
        var handler = new AlphavantageHandler(mockWebRequest, auditService, null, 0);

        var equity = new Instrument("US5949181045@14", "Microsoft", InstrumentType.EQUITY, true);
        equity.setAdditionalMaps(Map.of(AdditionalMaps.EQUITYSYMBOLS, Map.of("MSFT", "USD")));

        SecurityMetrics metrics = handler.importSecurityMetrics(equity);

        assertNotNull(metrics);
        assertEquals("US5949181045@14", metrics.getBusinesskey());
        assertEquals(MockWebRequestImpl.getLastQuarterEnd(LocalDate.now()), metrics.getFiscalEndDate());
        assertEquals("USD", metrics.getCurrencyCode());
        assertTrue(metrics.getRevenue() > 0);
        assertTrue(metrics.getNetIncome() > 0);
        assertTrue(metrics.getOperatingCashflow() > 0);
        assertTrue(metrics.getCapitalExpenditures() > 0);
        assertTrue(metrics.getTotalAssets() > 0);
        assertTrue(metrics.getTotalEquity() > 0);
        assertTrue(metrics.getSharesOutstanding() > 0);
        assertTrue(metrics.getDividendPerShare() > 0);
        assertNull(metrics.getEps());
        assertNull(metrics.getBeta());
        assertEquals(5, metrics.getHistoricalFreeCashflow().size());
        assertEquals(5, metrics.getHistoricalRevenue().size());
        assertEquals(5, metrics.getHistoricalNetIncome().size());
    }
}
