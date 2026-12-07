package io.agentgate.gateway.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

import io.agentgate.gateway.pipeline.ToolCallInterceptor;

/**
 * The module and layer boundaries chosen in ADR-0003, enforced on every build (C6).
 * Modules are the top-level packages under io.agentgate.gateway.
 */
@AnalyzeClasses(packages = "io.agentgate.gateway", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    private static final String ROOT = "io.agentgate.gateway.";

    @ArchTest
    static final ArchRule modulesHaveNoCycles = slices().matching("io.agentgate.gateway.(*)..")
            .should().beFreeOfCycles();

    @ArchTest
    static final ArchRule repositoriesStayInsideTheirModule = classes()
            .that().haveSimpleNameEndingWith("Repository")
            .should(onlyBeUsedFromTheirOwnModule());

    @ArchTest
    static final ArchRule policyEngineHasNoFrameworkDependencies = noClasses()
            .that().haveSimpleNameStartingWith("PolicyEngine")
            .or().haveSimpleName("Operator")
            .or().haveSimpleName("PolicyDocument")
            .should().dependOnClassesThat().resideInAPackage("org.springframework..");

    @ArchTest
    static final ArchRule domainModulesDoNotKnowAboutWeb = noClasses()
            .that().resideInAnyPackage(ROOT + "policy..", ROOT + "guard..", ROOT + "limits..", ROOT + "approval..",
                    ROOT + "audit..", ROOT + "killswitch..", ROOT + "registry..", ROOT + "identity..")
            .and().haveSimpleNameNotEndingWith("Controller")
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework.web..", "jakarta.servlet..");

    @ArchTest
    static final ArchRule guardsLiveInThePipeline = classes()
            .that().implement(ToolCallInterceptor.class)
            .should().resideInAPackage(ROOT + "pipeline");

    @ArchTest
    static final ArchRule mcpTransportDoesNotTouchPersistence = noClasses()
            .that().resideInAPackage(ROOT + "mcp..")
            .should().dependOnClassesThat().resideInAnyPackage("jakarta.persistence..", "org.springframework.jdbc..",
                    "org.springframework.data.jpa..");

    @ArchTest
    static final ArchRule onlyThePipelineCallsDownstreamTools = noClasses()
            .that().resideOutsideOfPackages(ROOT + "pipeline..", ROOT + "downstream..")
            .should().dependOnClassesThat().haveSimpleName("ToolAdapter");

    private static ArchCondition<JavaClass> onlyBeUsedFromTheirOwnModule() {
        return new ArchCondition<>("only be used from their own module") {
            @Override
            public void check(JavaClass repository, ConditionEvents events) {
                String module = module(repository.getPackageName());
                for (Dependency d : repository.getDirectDependenciesToSelf()) {
                    String origin = module(d.getOriginClass().getPackageName());
                    if (!origin.equals(module)) {
                        events.add(SimpleConditionEvent.violated(d, d.getDescription()));
                    }
                }
            }
        };
    }

    private static String module(String packageName) {
        if (!packageName.startsWith(ROOT)) return packageName;
        String rest = packageName.substring(ROOT.length());
        int dot = rest.indexOf('.');
        return dot < 0 ? rest : rest.substring(0, dot);
    }
}
