package com.kiosk.backend;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RestController;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

class ArchitectureTest {
  @Test
  void enforceDependencyDirection() {
    var application = new ClassFileImporter()
        .withImportOption(new ImportOption.DoNotIncludeTests())
        .importPackages("com.kiosk.backend");

    for (var type : application) {
      if (!type.isAnnotatedWith(RestController.class)) continue;
      for (var constructor : type.getConstructors()) {
        for (var dependency : constructor.getRawParameterTypes()) {
          org.junit.jupiter.api.Assertions.assertTrue(dependency.isInterface() || dependency.isEquivalentTo(String.class),
              () -> type.getName() + " injects a concrete dependency " + dependency.getName());
        }
      }
    }

    classes().that().resideInAPackage("..domain..")
        .should().onlyDependOnClassesThat().resideInAnyPackage("java..", "..domain..")
        .check(application);
    noClasses().that().areAnnotatedWith(RestController.class)
        .should().dependOnClassesThat().resideInAnyPackage(
            "org.springframework.jdbc..", "java.sql..", "org.postgresql..")
        .check(application);
    classes().that().haveSimpleNameEndingWith("UseCase")
        .or().haveSimpleNameEndingWith("Port")
        .should().beInterfaces().check(application);
    noClasses().that().haveSimpleNameEndingWith("UseCase")
        .or().haveSimpleNameEndingWith("Port")
        .or().haveSimpleNameEndingWith("Service")
        .should().dependOnClassesThat().resideInAPackage("jakarta.servlet..")
        .check(application);
    noClasses().that().haveNameMatching(".*[.](CreateSaleService|SalesService|AttendanceService|LocationService|TrackerService|FinanceQueryService)")
        .should().dependOnClassesThat().resideInAnyPackage(
            "org.springframework.jdbc..", "org.postgresql..", "java.sql..")
        .check(application);
  }
}
