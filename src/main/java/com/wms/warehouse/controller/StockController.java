package com.wms.warehouse.controller;

import com.wms.warehouse.entity.Product;
import com.wms.warehouse.entity.ProductBatch;
import com.wms.warehouse.repository.ProductBatchRepository;
import com.wms.warehouse.repository.ProductRepository;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Controller
public class StockController {
    private static final List<Integer> PERIODS = List.of(7, 14, 30);

    private final ProductRepository productRepository;
    private final ProductBatchRepository batchRepository;

    private record Stock(List<Product> products, Map<Long, Long> available, Map<Long, Long> expired,
                         Map<Long, Long> expiring, Map<Long, List<ProductBatch>> batchesByProduct) {}

    public StockController(ProductRepository productRepository, ProductBatchRepository batchRepository) {
        this.productRepository = productRepository;
        this.batchRepository = batchRepository;
    }

    @GetMapping("/stock")
    public String showStock(@RequestParam(name = "q", defaultValue = "") String query,
                            @RequestParam(name = "days", defaultValue = "7") int period,
                            @RequestParam(name = "risk", defaultValue = "false") boolean risk, Model model) {
        int days = days(period);
        LocalDate today = LocalDate.now();
        LocalDate soon = today.plusDays(days);
        Stock stock = stock(today, soon, query, risk);
        model.addAttribute("products", stock.products());
        model.addAttribute("total", stock.available());
        model.addAttribute("expired", stock.expired());
        model.addAttribute("expiring", stock.expiring());
        model.addAttribute("batchesByProduct", stock.batchesByProduct());
        model.addAttribute("query", query);
        model.addAttribute("days", days);
        model.addAttribute("periods", PERIODS);
        model.addAttribute("risk", risk);
        model.addAttribute("today", today);
        model.addAttribute("soon", soon);
        return "stock";
    }

    @GetMapping(value = "/stock", params = "format=csv")
    public ResponseEntity<byte[]> exportStock(@RequestParam(name = "q", defaultValue = "") String query,
                                               @RequestParam(name = "days", defaultValue = "7") int period,
                                               @RequestParam(name = "risk", defaultValue = "false") boolean risk) {
        LocalDate today = LocalDate.now();
        LocalDate soon = today.plusDays(days(period));
        Stock stock = stock(today, soon, query, risk);
        StringBuilder csv = new StringBuilder("\ufeffТовар;Единица;Доступно;Просрочено;Срок истекает до ")
                .append(soon).append("\r\n");
        for (Product product : stock.products()) {
            Long id = product.getId();
            csv.append(csvField(product.getName())).append(';').append(csvField(product.getUnit())).append(';')
                    .append(stock.available().getOrDefault(id, 0L)).append(';')
                    .append(stock.expired().getOrDefault(id, 0L)).append(';')
                    .append(stock.expiring().getOrDefault(id, 0L)).append("\r\n");
        }
        return ResponseEntity.ok().contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=stock-" + today + ".csv")
                .body(csv.toString().getBytes(StandardCharsets.UTF_8));
    }

    private Stock stock(LocalDate today, LocalDate soon, String query, boolean risk) {
        Map<Long, Long> available = new HashMap<>();
        Map<Long, Long> expired = new HashMap<>();
        Map<Long, Long> expiring = new HashMap<>();
        Map<Long, List<ProductBatch>> batchesByProduct = new HashMap<>();
        for (ProductBatch batch : batchRepository.findByQuantityGreaterThan(0)) {
            Long id = batch.getProduct().getId();
            long quantity = batch.getQuantity();
            LocalDate expires = batch.getExpirationDate();
            batchesByProduct.computeIfAbsent(id, key -> new ArrayList<>()).add(batch);
            if (expires != null && expires.isBefore(today)) {
                expired.merge(id, quantity, Long::sum);
                continue;
            }
            available.merge(id, quantity, Long::sum);
            if (expires != null && !expires.isAfter(soon)) {
                expiring.merge(id, quantity, Long::sum);
            }
        }
        String term = normalize(query.strip());
        List<Product> products = productRepository.findAll().stream()
                .filter(product -> normalize(product.getName()).contains(term))
                .filter(product -> !risk || expired.containsKey(product.getId()) || expiring.containsKey(product.getId()))
                .sorted(Comparator.comparing(product -> normalize(product.getName())))
                .toList();
        return new Stock(products, available, expired, expiring, batchesByProduct);
    }

    private static int days(int period) {
        return PERIODS.contains(period) ? period : PERIODS.getFirst();
    }

    private static String normalize(String value) {
        return value.toLowerCase(Locale.ROOT).replace('ё', 'е');
    }

    private static String csvField(String value) {
        String leading = value.stripLeading();
        if (!leading.isEmpty() && "=+-@".indexOf(leading.charAt(0)) >= 0) value = "'" + value;
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }
}
