package de.hf.myfinance.marketdata.webtools;

import com.google.gson.Gson;
import de.hf.myfinance.marketdata.importhandler.AlphavantageHandler;
import de.hf.myfinance.marketdata.importhandler.PolygonHandler;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Month;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Mock WebRequest implementation for non-production UAT environments (e.g. mftest on Cluster A)
 * where live Alpha Vantage calls are disabled due to license/rate limits.
 * Activated via {@code marketdata.mock.enabled=true}.
 */
@Component("MockWebRequestImpl")
@Primary
@ConditionalOnProperty(name = "marketdata.mock.enabled", havingValue = "true")
public class MockWebRequestImpl implements WebRequest {

    @Override
    public String getRequest(String url) {
        return new Gson().toJson(getJsonMapFromUrl(url));
    }

    @Override
    public Map<String, Object> getJsonMapFromUrl(String url) {
        if (url == null) {
            return Map.of();
        }
        String symbol = extractQueryParam(url, "symbol");
        if (symbol == null || symbol.isBlank()) {
            symbol = extractQueryParam(url, "from_symbol");
        }
        if (symbol == null || symbol.isBlank()) {
            symbol = "MOCK";
        }

        LocalDate lastUltimo = getLastQuarterEnd(LocalDate.now());

        if (url.startsWith(AlphavantageHandler.SECURITYMETRICS_SHARES_OUTSTANDING_URLPREFIX)) {
            return buildSharesOutstanding(symbol, lastUltimo);
        }
        if (url.startsWith(AlphavantageHandler.SECURITYMETRICS_DIVIDENDS_URLPREFIX)) {
            return buildDividends(symbol, lastUltimo);
        }
        if (url.startsWith(AlphavantageHandler.SECURITYMETRICS_CASHFLOWVIEW_URLPREFIX)) {
            return buildCashFlow(symbol, lastUltimo);
        }
        if (url.startsWith(AlphavantageHandler.SECURITYMETRICS_INCOMEVIEW_URLPREFIX)) {
            return buildIncomeStatement(symbol, lastUltimo);
        }
        if (url.startsWith(AlphavantageHandler.SECURITYMETRICS_BALANCEVIEW_URLPREFIX)) {
            return buildBalanceSheet(symbol, lastUltimo);
        }
        if (url.startsWith(AlphavantageHandler.EQ_URLPREFIX)) {
            return buildWeeklyTimeSeries();
        }
        if (url.startsWith(AlphavantageHandler.FX_URLPREFIX)) {
            return buildFxDailyTimeSeries();
        }
        if (url.startsWith(PolygonHandler.URLPREFIX)) {
            return buildPolygonPrevClose(symbol);
        }
        return Map.of();
    }

    /**
     * Returns the most recent quarter-end date (Mar 31, Jun 30, Sep 30, or Dec 31)
     * that is not in the future relative to {@code today}.
     */
    public static LocalDate getLastQuarterEnd(LocalDate today) {
        int year = today.getYear();
        LocalDate dec31 = LocalDate.of(year, Month.DECEMBER, 31);
        if (!dec31.isAfter(today)) {
            return dec31;
        }
        LocalDate sep30 = LocalDate.of(year, Month.SEPTEMBER, 30);
        if (!sep30.isAfter(today)) {
            return sep30;
        }
        LocalDate jun30 = LocalDate.of(year, Month.JUNE, 30);
        if (!jun30.isAfter(today)) {
            return jun30;
        }
        LocalDate mar31 = LocalDate.of(year, Month.MARCH, 31);
        if (!mar31.isAfter(today)) {
            return mar31;
        }
        return LocalDate.of(year - 1, Month.DECEMBER, 31);
    }

    private List<LocalDate> getLast4QuarterEnds(LocalDate lastUltimo) {
        List<LocalDate> dates = new ArrayList<>(4);
        YearMonth ym = YearMonth.from(lastUltimo);
        for (int i = 0; i < 4; i++) {
            dates.add(ym.minusMonths(i * 3L).atEndOfMonth());
        }
        return dates;
    }

    private List<LocalDate> getLast5AnnualEnds(LocalDate lastUltimo) {
        int latestAnnualYear = (lastUltimo.getMonth() == Month.DECEMBER && lastUltimo.getDayOfMonth() == 31)
                ? lastUltimo.getYear()
                : lastUltimo.getYear() - 1;
        List<LocalDate> dates = new ArrayList<>(5);
        for (int i = 0; i < 5; i++) {
            dates.add(LocalDate.of(latestAnnualYear - i, Month.DECEMBER, 31));
        }
        return dates;
    }

    private Map<String, Object> buildSharesOutstanding(String symbol, LocalDate lastUltimo) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        long baseShares = Math.round(rnd.nextDouble(50_000_000.0, 500_000_000.0));
        List<Map<String, String>> data = new ArrayList<>();
        for (LocalDate qDate : getLast4QuarterEnds(lastUltimo)) {
            long shares = Math.round(baseShares * rnd.nextDouble(0.98, 1.02));
            Map<String, String> entry = new HashMap<>();
            entry.put("date", qDate.toString());
            entry.put("shares_outstanding_diluted", String.valueOf(shares));
            entry.put("shares_outstanding_basic", String.valueOf(shares));
            data.add(entry);
        }
        Map<String, Object> map = new HashMap<>();
        map.put("symbol", symbol);
        map.put("status", "success");
        map.put("data", data);
        return map;
    }

    private Map<String, Object> buildDividends(String symbol, LocalDate lastUltimo) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        double amount = round2(rnd.nextDouble(0.2, 4.0));
        List<Map<String, String>> data = new ArrayList<>();
        for (LocalDate qDate : getLast4QuarterEnds(lastUltimo)) {
            Map<String, String> entry = new HashMap<>();
            entry.put("declaration_date", qDate.minusDays(20).toString());
            entry.put("ex_dividend_date", qDate.toString());
            entry.put("record_date", qDate.toString());
            entry.put("payment_date", qDate.plusDays(30).toString());
            entry.put("amount", String.valueOf(amount));
            data.add(entry);
        }
        Map<String, Object> map = new HashMap<>();
        map.put("symbol", symbol);
        map.put("data", data);
        return map;
    }

    private Map<String, Object> buildCashFlow(String symbol, LocalDate lastUltimo) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        double baseAnnualOcf = rnd.nextDouble(500_000_000.0, 8_000_000_000.0);

        List<Map<String, String>> annualReports = new ArrayList<>();
        List<LocalDate> annualDates = getLast5AnnualEnds(lastUltimo);
        for (int i = 0; i < annualDates.size(); i++) {
            double factor = Math.pow(0.93, i);
            long ocf = Math.round(baseAnnualOcf * factor);
            long capex = Math.round(ocf * rnd.nextDouble(0.15, 0.35));
            long dividend = Math.round(ocf * rnd.nextDouble(0.05, 0.20));
            Map<String, String> r = new HashMap<>();
            r.put("fiscalDateEnding", annualDates.get(i).toString());
            r.put("reportedCurrency", "USD");
            r.put("operatingCashflow", String.valueOf(ocf));
            r.put("capitalExpenditures", String.valueOf(capex));
            r.put("dividendPayout", String.valueOf(dividend));
            annualReports.add(r);
        }

        List<Map<String, String>> quarterlyReports = new ArrayList<>();
        for (LocalDate qDate : getLast4QuarterEnds(lastUltimo)) {
            long ocf = Math.round((baseAnnualOcf / 4.0) * rnd.nextDouble(0.9, 1.15));
            long capex = Math.round(ocf * rnd.nextDouble(0.15, 0.35));
            Map<String, String> r = new HashMap<>();
            r.put("fiscalDateEnding", qDate.toString());
            r.put("reportedCurrency", "USD");
            r.put("operatingCashflow", String.valueOf(ocf));
            r.put("capitalExpenditures", String.valueOf(capex));
            r.put("dividendPayout", "None");
            quarterlyReports.add(r);
        }

        Map<String, Object> map = new HashMap<>();
        map.put("symbol", symbol);
        map.put("annualReports", annualReports);
        map.put("quarterlyReports", quarterlyReports);
        return map;
    }

    private Map<String, Object> buildIncomeStatement(String symbol, LocalDate lastUltimo) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        double baseAnnualRevenue = rnd.nextDouble(2_000_000_000.0, 40_000_000_000.0);

        List<Map<String, String>> annualReports = new ArrayList<>();
        List<LocalDate> annualDates = getLast5AnnualEnds(lastUltimo);
        for (int i = 0; i < annualDates.size(); i++) {
            double factor = Math.pow(0.92, i);
            annualReports.add(buildIncomeReport(annualDates.get(i), baseAnnualRevenue * factor, rnd));
        }

        List<Map<String, String>> quarterlyReports = new ArrayList<>();
        for (LocalDate qDate : getLast4QuarterEnds(lastUltimo)) {
            quarterlyReports.add(buildIncomeReport(qDate, (baseAnnualRevenue / 4.0) * rnd.nextDouble(0.9, 1.15), rnd));
        }

        Map<String, Object> map = new HashMap<>();
        map.put("symbol", symbol);
        map.put("annualReports", annualReports);
        map.put("quarterlyReports", quarterlyReports);
        return map;
    }

    private Map<String, String> buildIncomeReport(LocalDate date, double revenue, ThreadLocalRandom rnd) {
        long rev = Math.round(revenue);
        long grossProfit = Math.round(rev * rnd.nextDouble(0.35, 0.65));
        long opIncome = Math.round(grossProfit * rnd.nextDouble(0.30, 0.55));
        long ebit = Math.round(opIncome * rnd.nextDouble(0.95, 1.05));
        long ebitda = Math.round(ebit * rnd.nextDouble(1.10, 1.30));
        long netIncome = Math.round(opIncome * rnd.nextDouble(0.70, 0.85));

        Map<String, String> r = new HashMap<>();
        r.put("fiscalDateEnding", date.toString());
        r.put("reportedCurrency", "USD");
        r.put("totalRevenue", String.valueOf(rev));
        r.put("grossProfit", String.valueOf(grossProfit));
        r.put("operatingIncome", String.valueOf(opIncome));
        r.put("ebit", String.valueOf(ebit));
        r.put("ebitda", String.valueOf(ebitda));
        r.put("netIncome", String.valueOf(netIncome));
        return r;
    }

    private Map<String, Object> buildBalanceSheet(String symbol, LocalDate lastUltimo) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        double baseAssets = rnd.nextDouble(5_000_000_000.0, 80_000_000_000.0);

        List<Map<String, String>> annualReports = new ArrayList<>();
        List<LocalDate> annualDates = getLast5AnnualEnds(lastUltimo);
        for (int i = 0; i < annualDates.size(); i++) {
            annualReports.add(buildBalanceReport(annualDates.get(i), baseAssets * Math.pow(0.95, i), rnd));
        }

        List<Map<String, String>> quarterlyReports = new ArrayList<>();
        for (LocalDate qDate : getLast4QuarterEnds(lastUltimo)) {
            quarterlyReports.add(buildBalanceReport(qDate, baseAssets * rnd.nextDouble(0.97, 1.03), rnd));
        }

        Map<String, Object> map = new HashMap<>();
        map.put("symbol", symbol);
        map.put("annualReports", annualReports);
        map.put("quarterlyReports", quarterlyReports);
        return map;
    }

    private Map<String, String> buildBalanceReport(LocalDate date, double assetsVal, ThreadLocalRandom rnd) {
        long totalAssets = Math.round(assetsVal);
        long totalLiabilities = Math.round(totalAssets * rnd.nextDouble(0.35, 0.60));
        long totalEquity = totalAssets - totalLiabilities;
        long currentLiabilities = Math.round(totalLiabilities * rnd.nextDouble(0.30, 0.50));
        long debt = Math.round(totalLiabilities * rnd.nextDouble(0.40, 0.70));
        long cash = Math.round(totalAssets * rnd.nextDouble(0.08, 0.25));
        long goodwill = Math.round(totalAssets * rnd.nextDouble(0.02, 0.15));

        Map<String, String> r = new HashMap<>();
        r.put("fiscalDateEnding", date.toString());
        r.put("reportedCurrency", "USD");
        r.put("totalAssets", String.valueOf(totalAssets));
        r.put("totalLiabilities", String.valueOf(totalLiabilities));
        r.put("shortLongTermDebtTotal", String.valueOf(debt));
        r.put("cashAndCashEquivalentsAtCarryingValue", String.valueOf(cash));
        r.put("goodwill", String.valueOf(goodwill));
        r.put("totalShareholderEquity", String.valueOf(totalEquity));
        r.put("totalCurrentLiabilities", String.valueOf(currentLiabilities));
        return r;
    }

    private Map<String, Object> buildWeeklyTimeSeries() {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        double basePrice = rnd.nextDouble(25.0, 350.0);
        LocalDate friday = LocalDate.now();
        while (friday.getDayOfWeek() != DayOfWeek.FRIDAY) {
            friday = friday.minusDays(1);
        }
        Map<String, Object> series = new HashMap<>();
        for (int i = 0; i < 4; i++) {
            double close = round2(basePrice * rnd.nextDouble(0.95, 1.05));
            series.put(friday.minusWeeks(i).toString(), Map.of("4. close", String.format(Locale.US, "%.2f", close)));
        }
        return Map.of("Weekly Time Series", series);
    }

    private Map<String, Object> buildFxDailyTimeSeries() {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        LocalDate day = LocalDate.now().minusDays(1);
        Map<String, Object> series = new HashMap<>();
        for (int i = 0; i < 4; i++) {
            double rate = round2(rnd.nextDouble(0.85, 1.15));
            series.put(day.minusDays(i).toString(), Map.of("4. close", String.format(Locale.US, "%.4f", rate)));
        }
        return Map.of("Time Series FX (Daily)", series);
    }

    private Map<String, Object> buildPolygonPrevClose(String symbol) {
        double close = round2(ThreadLocalRandom.current().nextDouble(25.0, 350.0));
        return Map.of(
                "ticker", symbol,
                "status", "OK",
                "results", List.of(Map.of("c", close)));
    }

    private String extractQueryParam(String url, String paramName) {
        int qIdx = url.indexOf('?');
        if (qIdx < 0) {
            return null;
        }
        for (String pair : url.substring(qIdx + 1).split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && pair.substring(0, eq).equals(paramName)) {
                return pair.substring(eq + 1);
            }
        }
        return null;
    }

    private double round2(double val) {
        return Math.round(val * 100.0) / 100.0;
    }
}
