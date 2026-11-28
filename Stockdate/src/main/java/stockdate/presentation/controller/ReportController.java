package stockdate.presentation.controller;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import stockdate.presentation.dto.response.ReportDTO;
import stockdate.service.ReportService;

import java.util.Locale;

@RestController
@RequestMapping("/api/admin/reports")
public class ReportController {

    private final ReportService reportService;

    public ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping("/monthly")
    public ReportDTO getMonthlyReport(@RequestParam String month) {
        return reportService.getMonthlyReport(month);
    }

    @GetMapping("/monthly.csv")
    public ResponseEntity<String> downloadMonthlyReport(@RequestParam String month) {
        ReportDTO report = reportService.getMonthlyReport(month);
        String wasteRate = report.wasteRatePercent() == null
                ? "N/A"
                : String.format(Locale.ROOT, "%.2f", report.wasteRatePercent());
        String csv = """
                Month,Entries (units),Dispatched (units),Discarded (units),Adjustments (units),Waste rate (%%)
                %s,%d,%d,%d,%d,%s
                """.formatted(report.month(), report.entries(), report.dispatched(), report.discarded(),
                report.adjustments(), wasteRate);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv"))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"stockdate-report-" + report.month() + ".csv\"")
                .body(csv);
    }
}
