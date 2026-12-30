package com.dtcc.intern.demo;

import com.dtcc.intern.demo.controller.PhaseController;
import com.dtcc.intern.demo.controller.QueryController;
import com.dtcc.intern.demo.service.RuleEngineService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Starts the whole application context with a deliberately unreachable PostgreSQL URL (the pool is
 * lazy), proving the wiring - Boot 4, Drools rule compilation, Swagger, conditional controllers
 * and scheduler - without needing a database. It does not prove any SQL.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:postgresql://localhost:1/none",
        "spring.datasource.username=none",
        "spring.datasource.password=none",
        "spring.datasource.hikari.initialization-fail-timeout=-1",
        // No database here: skip schema validation and JDBC metadata so the context can start. The real
        // validate run happens in PostgresWorkflowTest against a disposable database.
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.database=postgresql",
        "spring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false"
})
@AutoConfigureMockMvc
class ApplicationWiringTest {

    @Autowired
    private ApplicationContext context;
    @Autowired
    private MockMvc mvc;

    @Test
    void contextStarts_withRulesAndControllers_andSchedulerDisabledByDefault() {
        assertThat(context.getBean(RuleEngineService.class)).isNotNull();
        assertThat(context.getBean(PhaseController.class)).isNotNull();
        assertThat(context.getBean(QueryController.class)).isNotNull();
        assertThat(context.containsBean("navScheduler")).as("scheduler is disabled by default").isFalse();
        assertThat(context.getEnvironment().getProperty("fc.scheduler.enabled")).isEqualTo("false");
    }

    @Test
    void openApiDocumentListsEveryRequiredEndpoint() throws Exception {
        String api = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        for (String path : new String[]{"/api/phases/receipt", "/api/phases/execute", "/api/query/orders", "/api/query/orders/{referenceId}",
                "/api/query/orders/{referenceId}/history", "/api/query/nav", "/api/query/inbox", "/api/query/outbox",
                "/api/query/confirmed-orders", "/api/query/positions"}) {
            assertThat(api).as(path).contains("\"" + path + "\"");
        }
        for (String later : new String[]{"/api/phases/nav", "/api/phases/daily", "/api/phases/all", "/api/recon",
                "/api/query/positions/daily", "/api/query/recon", "/api/query/orders/{referenceId}/confirmation"}) {
            assertThat(api).as("not before its milestone: " + later).doesNotContain("\"" + later + "\"");
        }
    }
}
