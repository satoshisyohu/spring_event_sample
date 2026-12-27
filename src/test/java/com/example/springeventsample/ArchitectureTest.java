package com.example.springeventsample;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import jakarta.persistence.Entity;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

/**
 * docs/architecture/index.md のルールを検証する。メソッド名の先頭は、ルールの ID を表す
 */
class ArchitectureTest {

    private static final String ROOT = "com.example.springeventsample.";
    private static final String CONTROLLER = ROOT + "controller..";
    private static final String SERVICE = ROOT + "service..";
    private static final String DOMAIN = ROOT + "domain..";
    private static final String ADAPTER = ROOT + "adapter..";
    private static final String DTO = ROOT + "dto..";

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(new ImportOption.DoNotIncludeTests())
            .importPackages("com.example.springeventsample");

    @Test
    void A01_domainは他の層に依存しない() {
        check(noClasses().that().resideInAPackage(DOMAIN)
                .should().dependOnClassesThat().resideInAnyPackage(CONTROLLER, SERVICE, ADAPTER, DTO));
    }

    @Test
    void A02_serviceはadapterとcontrollerに依存しない() {
        check(noClasses().that().resideInAPackage(SERVICE)
                .should().dependOnClassesThat().resideInAnyPackage(ADAPTER, CONTROLLER));
    }

    @Test
    void A03_controllerはdomainとadapterに直接依存しない() {
        check(noClasses().that().resideInAPackage(CONTROLLER)
                .should().dependOnClassesThat().resideInAnyPackage(DOMAIN, ADAPTER));
    }

    @Test
    void A04_adapterはcontrollerとdtoに依存しない() {
        check(noClasses().that().resideInAPackage(ADAPTER)
                .should().dependOnClassesThat().resideInAnyPackage(CONTROLLER, DTO));
    }

    @Test
    void A05_Transactionalはserviceだけに付ける() {
        check(noMethods().that().areDeclaredInClassesThat().resideOutsideOfPackage(SERVICE)
                .should().beAnnotatedWith(Transactional.class));
        check(noClasses().that().resideOutsideOfPackage(SERVICE)
                .should().beAnnotatedWith(Transactional.class));
    }

    @Test
    void A06_JPAのEntityはadapterの外に渡さない() {
        check(classes().that().areAnnotatedWith(Entity.class)
                .should().resideInAPackage(ADAPTER)
                .andShould().onlyHaveDependentClassesThat().resideInAPackage(ADAPTER));
    }

    private static void check(ArchRule rule) {
        rule.check(CLASSES);
    }
}
