package de.hf.myfinance.marketdata;

import de.hf.myfinance.event.Event;
import de.hf.myfinance.marketdata.importhandler.AlphavantageHandler;
import de.hf.myfinance.marketdata.persistence.entities.InstrumentEntity;
import de.hf.myfinance.restmodel.AdditionalMaps;
import de.hf.myfinance.restmodel.AdditionalProperties;
import de.hf.myfinance.restmodel.InstrumentType;
import de.hf.myfinance.restmodel.SecurityMetrics;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.stream.binder.test.TestChannelBinderConfiguration;
import org.springframework.context.annotation.Import;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

@SpringBootTest(webEnvironment = RANDOM_PORT)
@Testcontainers
@Import({TestChannelBinderConfiguration.class})
public class SecurityMetricsImportTest extends EventProcessorTestBase {

    private static final String USD_KEY = "USD@10";
    private static final String EQUITY_KEY = "US0378331005@14";
    private static final String SYMBOL = "AAPL";

    private void seedUsdCurrency() {
        var usd = new InstrumentEntity();
        usd.setActive(true);
        usd.setInstrumentType(InstrumentType.CURRENCY);
        usd.setBusinesskey(USD_KEY);
        usd.setAdditionalProperties(new HashMap<>(Map.of(AdditionalProperties.CURRENCYCODE, "USD")));
        instrumentRepository.save(usd).block();
    }

    private void seedEquity(String businesskey, String symbol, String sourceOfMetrics) {
        var equity = new InstrumentEntity();
        equity.setActive(true);
        equity.setInstrumentType(InstrumentType.EQUITY);
        equity.setBusinesskey(businesskey);
        var props = new HashMap<AdditionalProperties, String>();
        if (sourceOfMetrics != null) {
            props.put(AdditionalProperties.SOURCEOFSECURITYMETRICS, sourceOfMetrics);
        }
        equity.setAdditionalProperties(props);
        equity.setAdditionalMaps(new HashMap<>(Map.of(
                AdditionalMaps.EQUITYSYMBOLS, new HashMap<>(Map.of(symbol, "USD")))));
        instrumentRepository.save(equity).block();
    }

    private void mockSharesOutstanding(String symbol, List<Map<String, String>> data) {
        Map<String, Object> response = new HashMap<>();
        response.put("symbol", symbol);
        response.put("status", "success");
        response.put("data", data);
        when(webRequestMock.getJsonMapFromUrl(
                AlphavantageHandler.SECURITYMETRICS_SHARES_OUTSTANDING_URLPREFIX + symbol + AlphavantageHandler.APIKEY_PARAM))
                .thenReturn(response);
    }

    private void mockDividends(String symbol, List<Map<String, String>> data) {
        Map<String, Object> response = new HashMap<>();
        response.put("symbol", symbol);
        response.put("data", data);
        when(webRequestMock.getJsonMapFromUrl(
                AlphavantageHandler.SECURITYMETRICS_DIVIDENDS_URLPREFIX + symbol + AlphavantageHandler.APIKEY_PARAM))
                .thenReturn(response);
    }

    private Map<String, String> sharesEntry(String date, String diluted, String basic) {
        Map<String, String> r = new HashMap<>();
        r.put("date", date);
        if (diluted != null) {
            r.put("shares_outstanding_diluted", diluted);
        }
        if (basic != null) {
            r.put("shares_outstanding_basic", basic);
        }
        return r;
    }

    private Map<String, String> dividendEntry(String declarationDate, String exDividendDate, String amount) {
        Map<String, String> r = new HashMap<>();
        if (declarationDate != null) {
            r.put("declaration_date", declarationDate);
        }
        r.put("ex_dividend_date", exDividendDate);
        r.put("record_date", exDividendDate);
        r.put("payment_date", exDividendDate);
        r.put("amount", amount);
        return r;
    }

    private void mockDefaultSharesAndDividends(String symbol) {
        mockSharesOutstanding(symbol, List.of(
                sharesEntry("2025-03-31", "1050", "1040"),
                sharesEntry("2025-06-30", "1000", "990"),
                sharesEntry("2024-12-31", "1100", "1090")));
        mockDividends(symbol, List.of(
                dividendEntry("2025-01-15", "2025-02-01", "1.50"),
                dividendEntry("2025-04-20", "2025-05-01", "1.69"),
                dividendEntry("None", "2025-08-01", "9.99")));
    }

    private Map<String, String> cashflowReport(String date, String ocf, String capex, String div) {
        Map<String, String> r = new HashMap<>();
        r.put("fiscalDateEnding", date);
        r.put("reportedCurrency", "USD");
        r.put("operatingCashflow", ocf);
        r.put("capitalExpenditures", capex);
        r.put("dividendPayout", div);
        return r;
    }

    private Map<String, String> incomeReport(String date, String rev, String ebit, String ebitda, String gp, String opInc, String netInc) {
        Map<String, String> r = new HashMap<>();
        r.put("fiscalDateEnding", date);
        r.put("reportedCurrency", "USD");
        r.put("totalRevenue", rev);
        r.put("ebit", ebit);
        r.put("ebitda", ebitda);
        r.put("grossProfit", gp);
        r.put("operatingIncome", opInc);
        r.put("netIncome", netInc);
        return r;
    }

    private Map<String, String> balanceReport(String date, String assets, String liab, String debt, String cash, String gw, String eq, String curLiab) {
        Map<String, String> r = new HashMap<>();
        r.put("fiscalDateEnding", date);
        r.put("reportedCurrency", "USD");
        r.put("totalAssets", assets);
        r.put("totalLiabilities", liab);
        r.put("shortLongTermDebtTotal", debt);
        r.put("cashAndCashEquivalentsAtCarryingValue", cash);
        r.put("goodwill", gw);
        r.put("totalShareholderEquity", eq);
        r.put("totalCurrentLiabilities", curLiab);
        return r;
    }

    private void mockReports(String symbol,
                             List<Map<String, String>> cfAnnual, List<Map<String, String>> cfQuarterly,
                             List<Map<String, String>> incAnnual, List<Map<String, String>> incQuarterly,
                             List<Map<String, String>> balAnnual, List<Map<String, String>> balQuarterly) {
        when(webRequestMock.getJsonMapFromUrl(
                AlphavantageHandler.SECURITYMETRICS_CASHFLOWVIEW_URLPREFIX + symbol + AlphavantageHandler.APIKEY_PARAM))
                .thenReturn(Map.of("symbol", symbol, "annualReports", cfAnnual, "quarterlyReports", cfQuarterly));
        when(webRequestMock.getJsonMapFromUrl(
                AlphavantageHandler.SECURITYMETRICS_INCOMEVIEW_URLPREFIX + symbol + AlphavantageHandler.APIKEY_PARAM))
                .thenReturn(Map.of("symbol", symbol, "annualReports", incAnnual, "quarterlyReports", incQuarterly));
        when(webRequestMock.getJsonMapFromUrl(
                AlphavantageHandler.SECURITYMETRICS_BALANCEVIEW_URLPREFIX + symbol + AlphavantageHandler.APIKEY_PARAM))
                .thenReturn(Map.of("symbol", symbol, "annualReports", balAnnual, "quarterlyReports", balQuarterly));
    }

    @Test
    void importSecurityMetrics_quarterlyTTM_sumsLast4QuartersAndUsesLatestBalanceSheet() {
        seedUsdCurrency();
        seedEquity(EQUITY_KEY, SYMBOL, "ALPHAVANTAGE");
        mockDefaultSharesAndDividends(SYMBOL);

        var cfAnnual = List.of(
                cashflowReport("2024-12-31", "400", "100", "50"),
                cashflowReport("2023-12-31", "300", "80", "40"));
        var cfQuarterly = List.of(
                cashflowReport("2025-06-30", "120", "30", "None"),
                cashflowReport("2025-03-31", "110", "25", "None"),
                cashflowReport("2024-12-31", "100", "20", "None"),
                cashflowReport("2024-09-30", "90", "15", "None"),
                cashflowReport("2024-06-30", "999", "999", "None")); // 5th quarter must be excluded

        var incAnnual = List.of(
                incomeReport("2024-12-31", "1000", "200", "250", "500", "190", "150"),
                incomeReport("2023-12-31", "900", "180", "220", "450", "170", "130"));
        var incQuarterly = List.of(
                incomeReport("2025-06-30", "300", "60", "70", "150", "55", "40"),
                incomeReport("2025-03-31", "280", "55", "65", "140", "50", "38"),
                incomeReport("2024-12-31", "260", "50", "60", "130", "45", "35"),
                incomeReport("2024-09-30", "240", "45", "55", "120", "40", "32"),
                incomeReport("2024-06-30", "999", "999", "999", "999", "999", "999"));

        var balAnnual = List.of(
                balanceReport("2024-12-31", "5000", "2000", "1000", "500", "100", "3000", "800"));
        var balQuarterly = List.of(
                balanceReport("2025-06-30", "5500", "2100", "1100", "600", "110", "3400", "850"),
                balanceReport("2025-03-31", "5300", "2050", "1050", "550", "105", "3250", "820"),
                balanceReport("2024-12-31", "5000", "2000", "1000", "500", "100", "3000", "800"),
                balanceReport("2024-09-30", "4900", "1950", "950", "480", "95", "2950", "790"));

        mockReports(SYMBOL, cfAnnual, cfQuarterly, incAnnual, incQuarterly, balAnnual, balQuarterly);

        SecurityMetrics result = marketDataService.importSecurityMetrics4InstrumentKey(EQUITY_KEY).block();

        assertNotNull(result);
        assertEquals(LocalDate.of(2025, 6, 30), result.getFiscalEndDate());
        assertEquals(USD_KEY, result.getCurrencyKey());
        assertEquals("USD", result.getCurrencyCode());
        assertEquals(1000.0, result.getSharesOutstanding());
        assertEquals(1.69, result.getDividendPerShare());
        assertNull(result.getEps());
        assertNull(result.getBeta());
        assertNull(result.getSector());
        assertNull(result.getCountry());
        // Sum of latest 4 quarters (excluding 5th quarter 999)
        assertEquals(420.0, result.getOperatingCashflow());
        assertEquals(90.0, result.getCapitalExpenditures());
        assertEquals(1080.0, result.getRevenue());
        assertEquals(210.0, result.getEbit());
        assertEquals(250.0, result.getEbitda());
        assertEquals(540.0, result.getGrossProfit());
        assertEquals(190.0, result.getOperatingIncome());
        assertEquals(145.0, result.getNetIncome());
        // Point-in-time from newest quarter 2025-06-30
        assertEquals(5500.0, result.getTotalAssets());
        assertEquals(2100.0, result.getTotalLiabilities());
        assertEquals(1100.0, result.getShortLongTermDebtTotal());
        assertEquals(600.0, result.getTotalCash());
        assertEquals(110.0, result.getGoodwill());
        assertEquals(3400.0, result.getTotalEquity());
        assertEquals(850.0, result.getCurrentLiabilities());
        // Annual historical maps & flags
        assertTrue(result.getHasDividendsOrBuyBacks());
        assertEquals(170.0, result.getOperatingIncomeLastYear());
        assertEquals(300.0, result.getHistoricalFreeCashflow().get(2024));
        assertEquals(1000.0, result.getHistoricalRevenue().get(2024));

        var messages = getMessages("securitymetricsupdated-out-0");
        assertEquals(1, messages.size());
    }

    @Test
    void importSecurityMetrics_fewerThan4Quarters_fallsBackToLatestAnnual() {
        seedUsdCurrency();
        seedEquity(EQUITY_KEY, SYMBOL, "ALPHAVANTAGE");
        mockDefaultSharesAndDividends(SYMBOL);

        var cfAnnual = List.of(cashflowReport("2024-12-31", "400", "100", "None"));
        var cfQuarterly = List.of(
                cashflowReport("2025-09-30", "120", "30", "None"),
                cashflowReport("2025-06-30", "110", "25", "None"),
                cashflowReport("2025-03-31", "100", "20", "None")); // only 3 quarters

        var incAnnual = List.of(incomeReport("2024-12-31", "1000", "200", "250", "500", "190", "150"));
        var incQuarterly = List.of(
                incomeReport("2025-09-30", "300", "60", "70", "150", "55", "40"),
                incomeReport("2025-06-30", "280", "55", "65", "140", "50", "38"));

        var balAnnual = List.of(balanceReport("2024-12-31", "5000", "2000", "1000", "500", "100", "3000", "800"));
        var balQuarterly = List.of(balanceReport("2025-09-30", "5500", "2100", "1100", "600", "110", "3400", "850"));

        mockReports(SYMBOL, cfAnnual, cfQuarterly, incAnnual, incQuarterly, balAnnual, balQuarterly);

        SecurityMetrics result = marketDataService.importSecurityMetrics4InstrumentKey(EQUITY_KEY).block();

        assertNotNull(result);
        assertEquals(LocalDate.of(2024, 12, 31), result.getFiscalEndDate());
        assertEquals(400.0, result.getOperatingCashflow());
        assertEquals(100.0, result.getCapitalExpenditures());
        assertEquals(1000.0, result.getRevenue());
        assertEquals(150.0, result.getNetIncome());
        assertEquals(5000.0, result.getTotalAssets());
        assertNull(result.getEps());
        assertEquals(1, getMessages("securitymetricsupdated-out-0").size());
    }

    @Test
    void importSecurityMetrics_sharesFallbackToBasicAndEmptyDividendsDefaultsToZero() {
        seedUsdCurrency();
        seedEquity(EQUITY_KEY, SYMBOL, "ALPHAVANTAGE");
        mockSharesOutstanding(SYMBOL, List.of(
                sharesEntry("2025-06-30", "None", "2500"),
                sharesEntry("2025-03-31", "2600", "2550")));
        mockDividends(SYMBOL, List.of());

        var cfAnnual = List.of(cashflowReport("2024-12-31", "400", "100", "None"));
        var incAnnual = List.of(incomeReport("2024-12-31", "1000", "200", "250", "500", "190", "150"));
        var balAnnual = List.of(balanceReport("2024-12-31", "5000", "2000", "1000", "500", "100", "3000", "800"));
        mockReports(SYMBOL, cfAnnual, List.of(), incAnnual, List.of(), balAnnual, List.of());

        SecurityMetrics result = marketDataService.importSecurityMetrics4InstrumentKey(EQUITY_KEY).block();

        assertNotNull(result);
        assertEquals(2500.0, result.getSharesOutstanding());
        assertEquals(0.0, result.getDividendPerShare());
        assertEquals(150.0, result.getNetIncome());
        assertNull(result.getEps());
    }

    @Test
    void importSecurityMetrics_fewerThan4QuartersAndNoAnnual_skipsAndEmitsNothing() {
        seedUsdCurrency();
        seedEquity(EQUITY_KEY, SYMBOL, "ALPHAVANTAGE");
        mockDefaultSharesAndDividends(SYMBOL);

        var cfQuarterly = List.of(
                cashflowReport("2025-06-30", "120", "30", "None"),
                cashflowReport("2025-03-31", "110", "25", "None"));
        var incQuarterly = List.of(
                incomeReport("2025-06-30", "300", "60", "70", "150", "55", "40"));
        var balQuarterly = List.of(
                balanceReport("2025-06-30", "5500", "2100", "1100", "600", "110", "3400", "850"));

        mockReports(SYMBOL, List.of(), cfQuarterly, List.of(), incQuarterly, List.of(), balQuarterly);

        SecurityMetrics result = marketDataService.importSecurityMetrics4InstrumentKey(EQUITY_KEY).block();

        assertNull(result);
        assertEquals(0, getMessages("securitymetricsupdated-out-0").size());
    }

    @Test
    void importSecurityMetrics_filtersOnlyEligibleEquities() {
        seedUsdCurrency();
        seedEquity(EQUITY_KEY, SYMBOL, "ALPHAVANTAGE");
        seedEquity("DE0007164600@14", "SAP", "MANUAL"); // must be filtered out
        mockDefaultSharesAndDividends(SYMBOL);

        var cfAnnual = List.of(cashflowReport("2024-12-31", "400", "100", "None"));
        var incAnnual = List.of(incomeReport("2024-12-31", "1000", "200", "250", "500", "190", "150"));
        var balAnnual = List.of(balanceReport("2024-12-31", "5000", "2000", "1000", "500", "100", "3000", "800"));
        mockReports(SYMBOL, cfAnnual, List.of(), incAnnual, List.of(), balAnnual, List.of());

        List<SecurityMetrics> imported = marketDataService.importSecurityMetrics().collectList().block();

        assertNotNull(imported);
        assertEquals(1, imported.size());
        assertEquals(EQUITY_KEY, imported.get(0).getBusinesskey());
    }

    @Test
    void saveSecurityMetricsProcessor_persistsToMongo() {
        var metrics = new SecurityMetrics();
        metrics.setBusinesskey(EQUITY_KEY);
        metrics.setCurrencyCode("USD");
        metrics.setCurrencyKey(USD_KEY);
        metrics.setFiscalEndDate(LocalDate.of(2025, 6, 30));
        metrics.setRevenue(1080.0);

        saveSecurityMetricsProcessor.accept(new Event<>(Event.Type.CREATE, EQUITY_KEY, metrics));

        var saved = securityMetricsRepository.findAll().collectList().block();
        assertNotNull(saved);
        assertEquals(1, saved.size());
        assertEquals(EQUITY_KEY, saved.get(0).getBusinesskey());
        assertEquals(LocalDate.of(2025, 6, 30), saved.get(0).getFiscalEndDate());
        assertEquals(1080.0, saved.get(0).getRevenue());
    }
}
