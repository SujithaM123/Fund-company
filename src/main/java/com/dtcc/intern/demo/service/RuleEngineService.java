package com.dtcc.intern.demo.service;

import com.dtcc.intern.demo.dto.AccountFact;
import com.dtcc.intern.demo.dto.HoldingFact;
import com.dtcc.intern.demo.dto.OrderFact;
import com.dtcc.intern.demo.dto.SecurityFact;
import com.dtcc.intern.demo.dto.ValidationResult;
import org.drools.model.codegen.ExecutableModelProject;
import org.kie.api.KieBase;
import org.kie.api.KieServices;
import org.kie.api.builder.KieBuilder;
import org.kie.api.builder.KieFileSystem;
import org.kie.api.builder.Message;
import org.kie.api.runtime.KieContainer;
import org.kie.api.runtime.StatelessKieSession;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Runs the Drools business-validation rules (src/main/resources/rules). Java services load the
 * data from the database, wrap it in facts and call one of the two stages; rules never touch the
 * database and only append structured violations (code + reason) to the result.
 */
@Service
public class RuleEngineService {

    private static final List<String> RULE_FILES = List.of(
            "common-validation.drl", "purchase-validation.drl", "redemption-validation.drl", "exchange-validation.drl");

    private final KieBase kieBase;

    public RuleEngineService() {
        KieServices services = KieServices.Factory.get();
        KieFileSystem fileSystem = services.newKieFileSystem();
        ClassLoader loader = RuleEngineService.class.getClassLoader();
        for (String file : RULE_FILES) {
            fileSystem.write("src/main/resources/rules/" + file,
                    services.getResources().newClassPathResource("rules/" + file, loader));
        }
        KieBuilder builder = services.newKieBuilder(fileSystem).buildAll(ExecutableModelProject.class);
        if (builder.getResults().hasMessages(Message.Level.ERROR)) {
            throw new IllegalStateException("Drools rules failed to compile: " + builder.getResults().getMessages(Message.Level.ERROR));
        }
        KieContainer container = services.newKieContainer(builder.getKieModule().getReleaseId());
        this.kieBase = container.getKieBase();
    }

    /** Stage 1 (before NAV): master data, order shape, currency, minimum investment, exchange pairing. */
    public ValidationResult validateReceipt(OrderFact order, AccountFact account, SecurityFact source, SecurityFact destination) {
        return run(order, account, source, destination, null);
    }

    /** Stage 2 (after NAV, inside the execution transaction): re-checks master status plus actual holdings and priced values. */
    public ValidationResult validateFinal(OrderFact order, AccountFact account, SecurityFact source, SecurityFact destination,
                                          HoldingFact holding) {
        return run(order, account, source, destination, holding);
    }

    private ValidationResult run(OrderFact order, AccountFact account, SecurityFact source, SecurityFact destination,
                                 HoldingFact holding) {
        List<Object> facts = new ArrayList<>();
        facts.add(order);
        facts.add(account);
        facts.add(source);
        if (destination != null) {
            facts.add(destination);
        }
        if (holding != null) {
            facts.add(holding);
        }
        ValidationResult result = new ValidationResult();
        StatelessKieSession session = kieBase.newStatelessKieSession();
        session.setGlobal("result", result);
        session.execute(facts);
        return result;
    }
}
