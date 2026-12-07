package de.hf.myfinance.marketdata.importhandler;

import de.hf.framework.audit.AuditService;
import de.hf.framework.audit.Severity;
import de.hf.myfinance.marketdata.persistence.DataReaderImpl;
import de.hf.myfinance.marketdata.persistence.KeyTsProjection;
import de.hf.myfinance.marketdata.webtools.WebRequest;
import de.hf.myfinance.restmodel.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Component
public class AlphavantageHandler implements ImportHandler {

    private final DataReaderImpl dataReaderImpl;

    WebRequest webRequest;
    AuditService auditService;

    public static final int MAXRETRYCOUNT = 3;
    public static final int SLEEPTIMEBEFORERETRY = 5000; // in milliseconds

    public static final String URLPREFIX = "https://www.alphavantage.co/query?function=";
    public static final String SYMBOL_PREFIX = "&symbol=";
    public static final String APIKEY_PARAM = "&apikey=";

    public static final String EQ_FUNCTION = "TIME_SERIES_WEEKLY";
    public static final String EQ_URLPREFIX = URLPREFIX + EQ_FUNCTION + SYMBOL_PREFIX;

    public static final String FX_FUNCTION = "FX_DAILY";
    public static final String FX_URLPREFIX = URLPREFIX + FX_FUNCTION + "&from_symbol=";
    public static final String FX_TO_EUR_PARAM = "&to_symbol=EUR";

    public static final String SECURITYMETRICS_SHARES_OUTSTANDING_FUNCTION = "SHARES_OUTSTANDING";
    public static final String SECURITYMETRICS_SHARES_OUTSTANDING_URLPREFIX = URLPREFIX
            + SECURITYMETRICS_SHARES_OUTSTANDING_FUNCTION
            + SYMBOL_PREFIX;
    public static final String SECURITYMETRICS_DIVIDENDS_FUNCTION = "DIVIDENDS";
    public static final String SECURITYMETRICS_DIVIDENDS_URLPREFIX = URLPREFIX
            + SECURITYMETRICS_DIVIDENDS_FUNCTION
            + SYMBOL_PREFIX;
    public static final String SECURITYMETRICS_INCOMEVIEW_FUNCTION = "INCOME_STATEMENT";
    public static final String SECURITYMETRICS_INCOMEVIEW_URLPREFIX = URLPREFIX + SECURITYMETRICS_INCOMEVIEW_FUNCTION
            + SYMBOL_PREFIX;
    public static final String SECURITYMETRICS_BALANCEVIEW_FUNCTION = "BALANCE_SHEET";
    public static final String SECURITYMETRICS_BALANCEVIEW_URLPREFIX = URLPREFIX + SECURITYMETRICS_BALANCEVIEW_FUNCTION
            + SYMBOL_PREFIX;
    public static final String SECURITYMETRICS_CASHFLOWVIEW_FUNCTION = "CASH_FLOW";
    public static final String SECURITYMETRICS_CASHFLOWVIEW_URLPREFIX = URLPREFIX
            + SECURITYMETRICS_CASHFLOWVIEW_FUNCTION
            + SYMBOL_PREFIX;

    private static final Integer NUMBER_OF_INSTRUMENT2IMPORT = 20;
    private static final Integer NUMBER_OF_INSTRUMENTMETRICS2IMPORT = 5;

    protected static final String AUDIT_MSG_TYPE = "AlphavantageHandler_Event";
    private final int sleepTimeBeforeRetry;
    private final String apiKey;

    @Autowired
    public AlphavantageHandler(
            WebRequest webRequest,
            AuditService auditService,
            DataReaderImpl dataReaderImpl,
            @Value("${marketdata.alphavantage.retry-delay-ms:5000}") int sleepTimeBeforeRetry,
            @Value("${marketdata.alphavantage.api-key:}") String apiKey) {
        this.webRequest = webRequest;
        this.auditService = auditService;
        this.dataReaderImpl = dataReaderImpl;
        this.sleepTimeBeforeRetry = sleepTimeBeforeRetry;
        this.apiKey = apiKey;
    }

    public AlphavantageHandler(WebRequest webRequest, AuditService auditService, DataReaderImpl dataReaderImpl, int sleepTimeBeforeRetry) {
        this(webRequest, auditService, dataReaderImpl, sleepTimeBeforeRetry, "");
    }

    public AlphavantageHandler(WebRequest webRequest, AuditService auditService, DataReaderImpl dataReaderImpl) {
        this(webRequest, auditService, dataReaderImpl, SLEEPTIMEBEFORERETRY, "");
    }

    public Map<LocalDate, EndOfDayPrice> importPrices(Instrument security) {
        final Map<LocalDate, EndOfDayPrice> values = new HashMap<>();
        InstrumentType securityType = security.getInstrumentType();
        if (securityType.equals(InstrumentType.EQUITY)) {
            var symbols = security.getAdditionalMaps().get(AdditionalMaps.EQUITYSYMBOLS);
            if (symbols != null && !symbols.isEmpty()) {
                symbols.keySet().forEach(s -> {
                    String url = EQ_URLPREFIX + s + APIKEY_PARAM + apiKey;
                    var currency = symbols.get(s);
                    var prices = getTimeSeries("Weekly Time Series", url);
                    add2Pricemap(values, currency, prices);
                });
            }
        } else if (securityType.equals(InstrumentType.CURRENCY)) {
            String currencyCode = security.getAdditionalProperties().get(AdditionalProperties.CURRENCYCODE);
            String url = FX_URLPREFIX + currencyCode + FX_TO_EUR_PARAM + APIKEY_PARAM + apiKey;
            var prices = getTimeSeries("Time Series FX (Daily)", url);
            add2Pricemap(values, Instrument.DEFAULTCURRENCY, prices);
        }

        return values;
    }

    private Map<LocalDate, EndOfDayPrice> add2Pricemap(Map<LocalDate, EndOfDayPrice> values, String currency,
            Map<LocalDate, Double> prices) {
        prices.entrySet().forEach(entry -> {
            var endOfDayPrice = new EndOfDayPrice(entry.getValue(), currency);
            values.put(entry.getKey(), endOfDayPrice);
        });
        return values;
    }

    private Map<LocalDate, Double> getTimeSeries(String timeSeriesName, String url) {
        Map<LocalDate, Double> prices = new HashMap<>();
        Map<String, Object> map = webRequest.getJsonMapFromUrl(url);
        Map<String, Object> timeSeries = (Map<String, Object>) map.get(timeSeriesName);
        if (timeSeries == null) {
            auditService.saveMessage("invalid request or no data for url " + url, Severity.ERROR, AUDIT_MSG_TYPE);
            if (map != null && map.containsKey("Error Message")) {
                auditService.saveMessage("Alphavantage report an error: " + map.get("Error Message"), Severity.ERROR,
                        AUDIT_MSG_TYPE);
            }
        } else {
            for (String dateString : timeSeries.keySet()) {
                try {
                    LocalDate date = LocalDate.parse(dateString);
                    String valueString = ((Map<String, String>) timeSeries.get(dateString)).get("4. close");
                    Double value = Double.parseDouble(valueString);

                    prices.put(date, value);

                } catch (Exception e) {
                    auditService.saveMessage("can not parse value for date" + dateString + " and url " + url,
                            Severity.ERROR, AUDIT_MSG_TYPE);
                }
            }
        }
        return prices;
    }

    @Override
    /**
     * filter active instruments with symbol and take 5 instruments with no 5 with
     * oldest prices
     */
    public Mono<List<Instrument>> filterInstruments(List<Instrument> instruments, Flux<KeyTsProjection> keyTsFlux) {
        List<Instrument> relevantInstruments = instruments.stream()
                .filter(i -> i.getInstrumentType().equals(InstrumentType.CURRENCY)
                        || (i.getAdditionalMaps() != null &&
                                i.getAdditionalMaps().get(AdditionalMaps.EQUITYSYMBOLS) != null))
                .collect(Collectors.toList());

        return getTopInstruments2Import(keyTsFlux, relevantInstruments, NUMBER_OF_INSTRUMENT2IMPORT);
    }

    @Override
    /**
     * filter active instruments with symbol and take 5 instruments with no 5 with
     * oldest fundamentals
     */
    public Mono<List<Instrument>> filterEQInstruments(List<Instrument> instruments, Flux<KeyTsProjection> keyTsFlux) {
        List<Instrument> relevantInstruments = instruments.stream()
                .filter(i -> (i.getAdditionalMaps() != null &&
                        i.getAdditionalMaps().get(AdditionalMaps.EQUITYSYMBOLS) != null))
                 .filter(i -> (i.getAdditionalProperties() != null &&
                        i.getAdditionalProperties().get(AdditionalProperties.SOURCEOFSECURITYMETRICS) != null) && 
                        (i.getAdditionalProperties().get(AdditionalProperties.SOURCEOFSECURITYMETRICS).equals("ALPHAVANTAGE")|| 
                         i.getAdditionalProperties().get(AdditionalProperties.SOURCEOFSECURITYMETRICS).equals("all")))
                .collect(Collectors.toList());

        return getTopInstruments2Import(keyTsFlux, relevantInstruments, NUMBER_OF_INSTRUMENTMETRICS2IMPORT);
    }

    private Mono<List<Instrument>> getTopInstruments2Import(Flux<KeyTsProjection> keyTsFlux,
            List<Instrument> relevantInstruments, int numberOfInstruments) {
        return keyTsFlux
                .collectMap(KeyTsProjection::getInstrumentBusinesskey, KeyTsProjection::getLastUpdateTs)
                .map(keyTsMap -> {
                    // 1. Instruments NOT in KeyTsProjection
                    List<Instrument> nonMatching = relevantInstruments.stream()
                            .filter(instr -> !keyTsMap.containsKey(instr.getBusinesskey()))
                            .limit(numberOfInstruments)
                            .collect(Collectors.toList());

                    // 2. Instruments that ARE in KeyTsProjection
                    List<Instrument> matchingSortedByOldestTs = relevantInstruments.stream()
                            .filter(instr -> keyTsMap.containsKey(instr.getBusinesskey()))
                            .sorted(Comparator.comparing(
                                    instr -> {
                                        LocalDateTime ts = keyTsMap.get(instr.getBusinesskey());
                                        return ts != null ? ts : LocalDateTime.MIN;
                                    }))
                            .limit(numberOfInstruments)
                            .collect(Collectors.toList());

                    // 3. Combine results
                    List<Instrument> combined = new ArrayList<>(nonMatching);
                    combined.addAll(matchingSortedByOldestTs);
                    return combined;
                });
    }

    @Override
    public SecurityMetrics importSecurityMetrics(Instrument security) {
        var securityMetrics = new SecurityMetrics();
        securityMetrics.setBusinesskey(security.getBusinesskey());
        securityMetrics.setDescription(security.getDescription());
        InstrumentType securityType = security.getInstrumentType();
        if (securityType.equals(InstrumentType.EQUITY)) {
            var symbols = security.getAdditionalMaps().get(AdditionalMaps.EQUITYSYMBOLS);
            if (symbols != null && !symbols.isEmpty()) {

                String symbol = symbols.keySet().stream()
                        .findFirst()
                        .orElseThrow(() -> new IllegalArgumentException(
                                "No symbol found for security: " + security.getBusinesskey()));
                securityMetrics = importSharesOutstanding(securityMetrics, symbol);
                securityMetrics = importDividends(securityMetrics, symbol);
                securityMetrics = importCashFlowView(securityMetrics, symbol);
                securityMetrics = importIncomeView(securityMetrics, symbol);
                securityMetrics = importBalanceView(securityMetrics, symbol);
            }
        }

        return securityMetrics;
    }

    private SecurityMetrics importBalanceView(SecurityMetrics securityMetrics, String symbol) {
        var returnvalue = securityMetrics;
        String url = SECURITYMETRICS_BALANCEVIEW_URLPREFIX + symbol + APIKEY_PARAM + apiKey;
        Map<String, Object> map = loadData(url);

        if (map == null || map.isEmpty()) {
            return returnvalue;
        }

        List<Map<String, String>> annualReports = (List<Map<String, String>>) map.get("annualReports");
        List<Map<String, String>> quarterlyReports = (List<Map<String, String>>) map.get("quarterlyReports");

        boolean hasAnnual = annualReports != null && !annualReports.isEmpty();
        boolean hasEnoughQuarterly = quarterlyReports != null && quarterlyReports.size() >= 4;
        if (!hasAnnual && !hasEnoughQuarterly) {
            return returnvalue;
        }

        LocalDate newestAnnualDate = getNewestAnnualDate(annualReports);
        LocalDate newestQuarterlyDate = getNewestQuarterlyDate(quarterlyReports);

        if (hasEnoughQuarterly && newestQuarterlyDate.isAfter(newestAnnualDate)) {
            Optional<Map<String, String>> latestQuarterlyReport = findReportByDate(quarterlyReports, newestQuarterlyDate);
            if (latestQuarterlyReport.isPresent()) {
                Map<String, String> report = latestQuarterlyReport.get();
                returnvalue = setCurrency(symbol, returnvalue, report);
                if (returnvalue.getFiscalEndDate() == null) {
                    returnvalue.setFiscalEndDate(newestQuarterlyDate);
                }
                applyBalanceFields(returnvalue, report);
            }
        } else if (hasAnnual) {
            Optional<Map<String, String>> latestAnnualReport = findReportByDate(annualReports, newestAnnualDate);
            if (latestAnnualReport.isPresent()) {
                Map<String, String> report = latestAnnualReport.get();
                returnvalue = setCurrency(symbol, returnvalue, report);
                if (returnvalue.getFiscalEndDate() == null) {
                    returnvalue.setFiscalEndDate(newestAnnualDate);
                }
                applyBalanceFields(returnvalue, report);
            }
        }

        return returnvalue;
    }

    private void applyBalanceFields(SecurityMetrics target, Map<String, String> report) {
        target.setTotalAssets(extractDoubleValueFromReport(report, "totalAssets"));
        target.setTotalLiabilities(extractDoubleValueFromReport(report, "totalLiabilities"));
        target.setShortLongTermDebtTotal(extractDoubleValueFromReport(report, "shortLongTermDebtTotal"));
        target.setTotalCash(extractDoubleValueFromReport(report, "cashAndCashEquivalentsAtCarryingValue"));
        target.setGoodwill(extractDoubleValueFromReport(report, "goodwill"));
        target.setTotalEquity(extractDoubleValueFromReport(report, "totalShareholderEquity"));
        target.setCurrentLiabilities(extractDoubleValueFromReport(report, "totalCurrentLiabilities"));
    }

    private SecurityMetrics importCashFlowView(SecurityMetrics securityMetrics, String symbol) {
        var returnvalue = securityMetrics;
        String url = SECURITYMETRICS_CASHFLOWVIEW_URLPREFIX + symbol + APIKEY_PARAM + apiKey;
        Map<String, Object> map = loadData(url);

        if (map == null || map.isEmpty()) {
            return returnvalue;
        }

        List<Map<String, String>> annualReports = (List<Map<String, String>>) map.get("annualReports");
        List<Map<String, String>> quarterlyReports = (List<Map<String, String>>) map.get("quarterlyReports");

        boolean hasAnnual = annualReports != null && !annualReports.isEmpty();
        boolean hasEnoughQuarterly = quarterlyReports != null && quarterlyReports.size() >= 4;
        if (!hasAnnual && !hasEnoughQuarterly) {
            return returnvalue;
        }

        LocalDate newestAnnualDate = getNewestAnnualDate(annualReports);
        LocalDate newestQuarterlyDate = getNewestQuarterlyDate(quarterlyReports);
        Optional<Map<String, String>> newestAnnualReportOpt = hasAnnual
                ? findReportByDate(annualReports, newestAnnualDate)
                : Optional.empty();
        if (newestAnnualReportOpt.isPresent()) {
            returnvalue.setHasDividendsOrBuyBacks(getHasDividendsOrBuyBacks(newestAnnualReportOpt.get()));
        }

        if (hasEnoughQuarterly && newestQuarterlyDate.isAfter(newestAnnualDate)) {
            Optional<Map<String, String>> latestQuarterlyReport = findReportByDate(quarterlyReports, newestQuarterlyDate);
            if (latestQuarterlyReport.isPresent()) {
                returnvalue = setCurrency(symbol, returnvalue, latestQuarterlyReport.get());
                List<Map<String, String>> latest4Reports = getLatest4Reports(quarterlyReports);
                if (returnvalue.getFiscalEndDate() == null) {
                    returnvalue.setFiscalEndDate(newestQuarterlyDate);
                }
                returnvalue.setOperatingCashflow(extractAndAggragateValueFromLast4Reports(latest4Reports, "operatingCashflow"));
                returnvalue.setCapitalExpenditures(extractAndAggragateValueFromLast4Reports(latest4Reports, "capitalExpenditures"));
            }
        } else if (newestAnnualReportOpt.isPresent()) {
            Map<String, String> newestAnnualReport = newestAnnualReportOpt.get();
            returnvalue = setCurrency(symbol, returnvalue, newestAnnualReport);
            if (returnvalue.getFiscalEndDate() == null) {
                returnvalue.setFiscalEndDate(newestAnnualDate);
            }
            returnvalue.setOperatingCashflow(extractDoubleValueFromReport(newestAnnualReport, "operatingCashflow"));
            returnvalue.setCapitalExpenditures(extractDoubleValueFromReport(newestAnnualReport, "capitalExpenditures"));
        }

        if (hasAnnual) {
            Map<Integer, Double> historicalFCF = new HashMap<>();
            annualReports.forEach(report -> {
                var date = LocalDate.parse(report.get("fiscalDateEnding"));
                var operatingCashflow = extractDoubleValueFromReport(report, "operatingCashflow");
                var capitalExpenditures = extractDoubleValueFromReport(report, "capitalExpenditures");
                historicalFCF.put(date.getYear(), operatingCashflow - capitalExpenditures);
            });
            returnvalue.setHistoricalFreeCashflow(historicalFCF);
        }

        return returnvalue;
    }

    private Boolean getHasDividendsOrBuyBacks(Map<String, String> report) {
        var paymentsForRepurchaseOfCommonStock = report.get("paymentsForRepurchaseOfCommonStock");
        var paymentsForRepurchaseOfEquity = report.get("paymentsForRepurchaseOfEquity");
        var paymentsForRepurchaseOfPreferredStock = report.get("paymentsForRepurchaseOfPreferredStock");
        var dividendPayout = report.get("dividendPayout");
        if(
            (paymentsForRepurchaseOfCommonStock!=null && !paymentsForRepurchaseOfCommonStock.equals("None"))||
            (paymentsForRepurchaseOfEquity!=null && !paymentsForRepurchaseOfEquity.equals("None"))||
            (paymentsForRepurchaseOfPreferredStock!=null && !paymentsForRepurchaseOfPreferredStock.equals("None"))||
            (dividendPayout!=null && !dividendPayout.equals("None"))
        ){
            return true;
        } 
        return false;
    }

    private Map<String, Object> loadData(String url) {
        Map<String, Object> map = null;
        var retryCount = 0;
        while(map==null && retryCount<MAXRETRYCOUNT){
            //wait before request - only 1 per second allowed
            if (sleepTimeBeforeRetry > 0) {
                try {
                    Thread.sleep(sleepTimeBeforeRetry); 
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            map = webRequest.getJsonMapFromUrl(url);
            if( map!=null && map.get("symbol") == null && map.get("Symbol") == null) {
                map = null;
            }
            if(map==null || map.isEmpty()){
                retryCount++;
                if(retryCount>=MAXRETRYCOUNT ){
                    auditService.saveMessage("no content from url " + url + " after "+retryCount+" tries", Severity.ERROR, AUDIT_MSG_TYPE);
                } else {   
                    auditService.saveMessage("no content from url" + url + " retry "+retryCount, Severity.WARN, AUDIT_MSG_TYPE); 
                }
            } 
        }
        return map;
    }

    private SecurityMetrics importIncomeView(SecurityMetrics securityMetrics, String symbol) {
        var returnvalue = securityMetrics;
        String url = SECURITYMETRICS_INCOMEVIEW_URLPREFIX + symbol + APIKEY_PARAM + apiKey;
        Map<String, Object> map = loadData(url);

        if (map == null || map.isEmpty()) {
            return returnvalue;
        }

        List<Map<String, String>> annualReports = (List<Map<String, String>>) map.get("annualReports");
        List<Map<String, String>> quarterlyReports = (List<Map<String, String>>) map.get("quarterlyReports");

        boolean hasAnnual = annualReports != null && !annualReports.isEmpty();
        boolean hasEnoughQuarterly = quarterlyReports != null && quarterlyReports.size() >= 4;
        if (!hasAnnual && !hasEnoughQuarterly) {
            return returnvalue;
        }

        LocalDate newestAnnualDate = getNewestAnnualDate(annualReports);
        LocalDate newestQuarterlyDate = getNewestQuarterlyDate(quarterlyReports);

        if (hasEnoughQuarterly && newestQuarterlyDate.isAfter(newestAnnualDate)) {
            Optional<Map<String, String>> latestQuarterlyReport = findReportByDate(quarterlyReports, newestQuarterlyDate);
            if (latestQuarterlyReport.isPresent()) {
                returnvalue = setCurrency(symbol, returnvalue, latestQuarterlyReport.get());
                List<Map<String, String>> latest4Reports = getLatest4Reports(quarterlyReports);
                if (returnvalue.getFiscalEndDate() == null) {
                    returnvalue.setFiscalEndDate(newestQuarterlyDate);
                }
                returnvalue.setRevenue(extractAndAggragateValueFromLast4Reports(latest4Reports, "totalRevenue"));
                returnvalue.setEbit(extractAndAggragateValueFromLast4Reports(latest4Reports, "ebit"));
                returnvalue.setEbitda(extractAndAggragateValueFromLast4Reports(latest4Reports, "ebitda"));
                returnvalue.setGrossProfit(extractAndAggragateValueFromLast4Reports(latest4Reports, "grossProfit"));
                returnvalue.setOperatingIncome(extractAndAggragateValueFromLast4Reports(latest4Reports, "operatingIncome"));
                returnvalue.setNetIncome(extractAndAggragateValueFromLast4Reports(latest4Reports, "netIncome"));
            }
        } else if (hasAnnual) {
            Optional<Map<String, String>> latestAnnualReport = findReportByDate(annualReports, newestAnnualDate);
            if (latestAnnualReport.isPresent()) {
                Map<String, String> report = latestAnnualReport.get();
                returnvalue = setCurrency(symbol, returnvalue, report);
                if (returnvalue.getFiscalEndDate() == null) {
                    returnvalue.setFiscalEndDate(newestAnnualDate);
                }
                returnvalue.setRevenue(extractDoubleValueFromReport(report, "totalRevenue"));
                returnvalue.setEbit(extractDoubleValueFromReport(report, "ebit"));
                returnvalue.setEbitda(extractDoubleValueFromReport(report, "ebitda"));
                returnvalue.setGrossProfit(extractDoubleValueFromReport(report, "grossProfit"));
                returnvalue.setOperatingIncome(extractDoubleValueFromReport(report, "operatingIncome"));
                returnvalue.setNetIncome(extractDoubleValueFromReport(report, "netIncome"));
            }
        }

        if (hasAnnual) {
            Map<Integer, Double> historicalRevenue = new HashMap<>();
            Map<Integer, Double> historicalNetIncome = new HashMap<>();
            Map<Integer, Double> historicalOperatingIncome = new HashMap<>();
            annualReports.forEach(report -> {
                var date = LocalDate.parse(report.get("fiscalDateEnding"));
                historicalRevenue.put(date.getYear(), extractDoubleValueFromReport(report, "totalRevenue"));
                historicalNetIncome.put(date.getYear(), extractDoubleValueFromReport(report, "netIncome"));
                historicalOperatingIncome.put(date.getYear(), extractDoubleValueFromReport(report, "operatingIncome"));
            });

            returnvalue.setHistoricalRevenue(historicalRevenue);
            returnvalue.setHistoricalNetIncome(historicalNetIncome);
            if (historicalOperatingIncome.size() >= 2) {
                List<Integer> sortedYears = new ArrayList<>(historicalOperatingIncome.keySet());
                sortedYears.sort(Comparator.reverseOrder());
                Integer secondNewestYear = sortedYears.get(1);
                returnvalue.setOperatingIncomeLastYear(historicalOperatingIncome.get(secondNewestYear));
            }
        }
        return returnvalue;
    }

    private Optional<Map<String, String>> findReportByDate(List<Map<String, String>> reports, LocalDate targetDate) {
        return reports.stream()
                .filter(report -> LocalDate.parse(report.get("fiscalDateEnding")).equals(targetDate))
                .findFirst();
    }

    private SecurityMetrics setCurrency(String symbol, SecurityMetrics securityMetrics,
            Map<String, String> latestAnnualReport) {
        var returnvalue = securityMetrics;
        var currencyFromReport = latestAnnualReport.get("reportedCurrency");
        if(currencyFromReport==null || currencyFromReport.isEmpty()|| currencyFromReport.toLowerCase().equals("none")){
            auditService.saveMessage("No reportedCurrency in report for " + symbol, Severity.INFO, AUDIT_MSG_TYPE);
            return returnvalue;
        }
        if (returnvalue.getCurrencyCode() == null || returnvalue.getCurrencyCode().isEmpty()) {
            returnvalue.setCurrencyCode(latestAnnualReport.get("reportedCurrency"));
        } else if (!returnvalue.getCurrencyCode().equals(latestAnnualReport.get("reportedCurrency"))) {
            auditService.saveMessage("Currency mismatch in report for " + symbol, Severity.ERROR, AUDIT_MSG_TYPE);
        }
        return returnvalue;
    }

    private double extractDoubleValueFromReport(Map<String, String> report, String propertyKey) {
        return parseDouble(report.get(propertyKey));
    }

    private double extractAndAggragateValueFromLast4Reports(List<Map<String, String>> latest4Reports, String propertyKey) {
        return latest4Reports.stream()
                .mapToDouble(report -> parseDouble(report.get(propertyKey)))
                .sum();
    }

    private List<Map<String, String>> getLatest4Reports(List<Map<String, String>> quarterlyReports) {
        List<Map<String, String>> latest4Reports = quarterlyReports.stream()
                .sorted(Comparator
                        .comparing((Map<String, String> report) -> LocalDate.parse(report.get("fiscalDateEnding")))
                        .reversed())
                .limit(4)
                .toList();
        return latest4Reports;
    }

    private LocalDate getNewestQuarterlyDate(List<Map<String, String>> quarterlyReports) {
        LocalDate newestQuarterlyDate = LocalDate.MIN;
        if (quarterlyReports != null && !quarterlyReports.isEmpty()) {
            newestQuarterlyDate = quarterlyReports.stream()
                    .map(report -> LocalDate.parse(report.get("fiscalDateEnding")))
                    .max(LocalDate::compareTo)
                    .orElse(LocalDate.MIN);
        }
        return newestQuarterlyDate;
    }

    private LocalDate getNewestAnnualDate(List<Map<String, String>> annualReports) {
        if (annualReports == null || annualReports.isEmpty()) {
            return LocalDate.MIN;
        }
        return annualReports.stream()
                .map(report -> LocalDate.parse(report.get("fiscalDateEnding")))
                .max(LocalDate::compareTo)
                .orElse(LocalDate.MIN);
    }

    private SecurityMetrics importSharesOutstanding(SecurityMetrics securityMetrics, String symbol) {
        String url = SECURITYMETRICS_SHARES_OUTSTANDING_URLPREFIX + symbol + APIKEY_PARAM + apiKey;
        Map<String, Object> map = loadData(url);
        if (map == null || map.isEmpty()) {
            return securityMetrics;
        }
        List<Map<String, String>> data = (List<Map<String, String>>) map.get("data");
        if (data == null || data.isEmpty()) {
            return securityMetrics;
        }
        Optional<Map<String, String>> latestEntry = findLatestEntryByDateField(data, "date");
        if (latestEntry.isPresent()) {
            Map<String, String> entry = latestEntry.get();
            Optional<Double> diluted = parseOptionalDouble(entry.get("shares_outstanding_diluted"));
            Optional<Double> basic = parseOptionalDouble(entry.get("shares_outstanding_basic"));
            diluted.or(() -> basic).ifPresent(securityMetrics::setSharesOutstanding);
        }
        return securityMetrics;
    }

    private SecurityMetrics importDividends(SecurityMetrics securityMetrics, String symbol) {
        String url = SECURITYMETRICS_DIVIDENDS_URLPREFIX + symbol + APIKEY_PARAM + apiKey;
        Map<String, Object> map = loadData(url);
        if (map == null || map.isEmpty()) {
            return securityMetrics;
        }
        List<Map<String, String>> data = (List<Map<String, String>>) map.get("data");
        if (data == null || data.isEmpty()) {
            securityMetrics.setDividendPerShare(0.0);
            return securityMetrics;
        }
        Optional<Map<String, String>> latestEntry = findLatestEntryByDateField(data, "declaration_date");
        if (latestEntry.isPresent()) {
            securityMetrics.setDividendPerShare(extractDoubleValueFromReport(latestEntry.get(), "amount"));
        } else {
            securityMetrics.setDividendPerShare(0.0);
        }
        return securityMetrics;
    }

    private Optional<Map<String, String>> findLatestEntryByDateField(List<Map<String, String>> entries, String dateField) {
        Map<String, String> latestEntry = null;
        LocalDate latestDate = null;
        for (Map<String, String> entry : entries) {
            Optional<LocalDate> parsedDate = parseLocalDate(entry.get(dateField));
            if (parsedDate.isPresent() && (latestDate == null || parsedDate.get().isAfter(latestDate))) {
                latestDate = parsedDate.get();
                latestEntry = entry;
            }
        }
        return Optional.ofNullable(latestEntry);
    }

    private Optional<LocalDate> parseLocalDate(String value) {
        if (value == null || value.isBlank() || value.equalsIgnoreCase("none")) {
            return Optional.empty();
        }
        try {
            return Optional.of(LocalDate.parse(value));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    private Optional<Double> parseOptionalDouble(Object value) {
        if (value == null) {
            return Optional.empty();
        }
        String str = value.toString().trim();
        if (str.isEmpty() || str.equalsIgnoreCase("none")) {
            return Optional.empty();
        }
        try {
            return Optional.of(Double.parseDouble(str));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private Double parseDouble(Object value) {
        return parseOptionalDouble(value).orElse(0.0);
    }

}
