package com.example.springeventsample;

import com.example.springeventsample.domain.BusinessException;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import jakarta.annotation.Resource;
import jakarta.persistence.Entity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.assignableTo;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/**
 * docs/ のルールと、springboot-dev プラグインの共通ルール (CM、EC) を検証する。
 * メソッド名の先頭は、ルールの ID を表す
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
    void A03_controllerは業務の例外を除きdomainとadapterに直接依存しない() {
        check(noClasses().that().resideInAPackage(CONTROLLER)
                .should().dependOnClassesThat(resideInAnyPackage(DOMAIN, ADAPTER)
                        .and(not(assignableTo(BusinessException.class)))));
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

    @Test
    void D08_domainはHTTPを知らない() {
        check(noClasses().that().resideInAPackage(DOMAIN)
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework.http..", "org.springframework.web..", "jakarta.servlet.."));
    }

    @Test
    void CM01_コンストラクタインジェクションだけを使う() {
        check(noFields().should().beAnnotatedWith(Autowired.class)
                .orShould().beAnnotatedWith(Value.class)
                .orShould().beAnnotatedWith(Resource.class));
        check(noMethods().should().beAnnotatedWith(Autowired.class));
    }

    @Test
    void CM02_依存は5個までにする() {
        check(classes().that().areMetaAnnotatedWith(Component.class)
                .and().areNotMetaAnnotatedWith(Configuration.class)
                .should(haveAtMostDependencies(5)));
    }

    @Test
    void CM03_パッケージの循環依存を作らない() {
        check(slices().matching(ROOT + "(*)..").should().beFreeOfCycles());
        check(slices().matching(ROOT + "domain.(*)..").should().beFreeOfCycles());
    }

    @Test
    void CM11_現在時刻はClockから取得する() {
        check(noClasses().should().callMethod(LocalDateTime.class, "now")
                .orShould().callMethod(LocalDate.class, "now")
                .orShould().callMethod(LocalTime.class, "now")
                .orShould().callMethod(ZonedDateTime.class, "now")
                .orShould().callMethod(OffsetDateTime.class, "now")
                .orShould().callMethod(Instant.class, "now"));
    }

    @Test
    void EC05_リトライはadapterだけで行う() {
        check(noMethods().that().areDeclaredInClassesThat().resideOutsideOfPackage(ADAPTER)
                .should().beAnnotatedWith(Retryable.class));
        check(noClasses().that().resideOutsideOfPackage(ADAPTER)
                .should().beAnnotatedWith(Retryable.class));
    }

    private static ArchCondition<JavaClass> haveAtMostDependencies(int max) {
        return new ArchCondition<>("have at most " + max + " constructor parameters") {
            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                javaClass.getConstructors().stream()
                        .filter(constructor -> constructor.getRawParameterTypes().size() > max)
                        .forEach(constructor -> events.add(SimpleConditionEvent.violated(
                                constructor, constructor.getDescription() + " の依存が" + max + "個を超えています")));
            }
        };
    }

    private static void check(ArchRule rule) {
        rule.check(CLASSES);
    }
}
