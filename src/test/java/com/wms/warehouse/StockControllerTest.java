package com.wms.warehouse;

import com.wms.warehouse.config.SecurityConfig;
import com.wms.warehouse.controller.StockController;
import com.wms.warehouse.entity.Product;
import com.wms.warehouse.entity.ProductBatch;
import com.wms.warehouse.repository.ProductBatchRepository;
import com.wms.warehouse.repository.ProductRepository;
import com.wms.warehouse.service.CustomUserDetailsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(StockController.class)
@Import(SecurityConfig.class)
class StockControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean ProductRepository products;
    @MockitoBean ProductBatchRepository batches;
    @MockitoBean CustomUserDetailsService users;

    @BeforeEach
    void data() {
        Product item = product(1, "Свёкла");
        Product other = product(2, "Рис");
        when(products.findAll()).thenReturn(List.of(item, other));
        LocalDate today = LocalDate.now();
        when(batches.findByQuantityGreaterThan(0)).thenReturn(List.of(
                batch(item, today.minusDays(1), 2), batch(item, today.plusDays(14), 3),
                batch(item, today.plusDays(15), 5), batch(other, null, 7)));
    }

    @Test
    @WithMockUser(roles = "WAREHOUSE")
    void rendersFilteredPageAndDownloadsSameRows() throws Exception {
        mvc.perform(get("/stock").param("q", "СВЕК").param("risk", "true").param("days", "14"))
                .andExpect(status().isOk())
                .andExpect(view().name("stock"))
                .andExpect(content().string(containsString("Свёкла")))
                .andExpect(content().string(not(containsString(">Рис<"))));
        mvc.perform(get("/stock").param("format", "csv").param("risk", "true").param("days", "14"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("attachment; filename=stock-")))
                .andExpect(content().string(containsString("\"Свёкла\";\"шт.\";8;2;3")))
                .andExpect(content().string(not(containsString("Рис"))));
    }

    @Test
    @WithMockUser(roles = "UNRELATED")
    void protectsStockExportWithTheSameRoleAsThePage() throws Exception {
        mvc.perform(get("/stock").param("format", "csv")).andExpect(status().isForbidden());
    }

    private static Product product(long id, String name) {
        Product product = new Product();
        product.setId(id);
        product.setName(name);
        product.setUnit("шт.");
        return product;
    }

    private static ProductBatch batch(Product product, LocalDate expiration, int quantity) {
        ProductBatch batch = new ProductBatch();
        batch.setProduct(product);
        batch.setExpirationDate(expiration);
        batch.setQuantity(quantity);
        return batch;
    }
}
