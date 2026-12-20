package ru.fisher.ToolsMarket.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.supplierimport.ImportItemService;

import java.io.InputStream;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ContextConfiguration(initializers = PostgresTestConfig.class)
@TestPropertySource(properties = "server.forward-headers-strategy=framework")
class ForwardedHeadersRedirectTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ImportItemService itemService;

    @Test
    void prodProfileEnablesForwardedHeaders() throws Exception {
        Properties properties = new Properties();
        try (InputStream in = new ClassPathResource("application-prod.properties").getInputStream()) {
            properties.load(in);
        }
        assertEquals("framework", properties.getProperty("server.forward-headers-strategy"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void itemActionRedirectUsesHttpsFromForwardedProto() throws Exception {
        mockMvc.perform(post("/admin/supplier-import/7/items/3")
                        .with(csrf())
                        .header("Host", "18wolt.ru")
                        .header("X-Forwarded-Host", "18wolt.ru")
                        .header("X-Forwarded-Proto", "https")
                        .param("action", "approve")
                        .param("returnQuery", "page=0"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", "https://18wolt.ru/admin/supplier-import/7?page=0"));
    }
}
