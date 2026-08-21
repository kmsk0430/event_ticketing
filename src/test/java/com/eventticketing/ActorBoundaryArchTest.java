package com.eventticketing;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * 행위자 패키지 경계를 빌드가 강제한다.
 *
 * <p>구조 규칙: admin(관리자 진입점)과 user(사용자 진입점)는 서로를 모르고,
 * core(공유 커널: 엔티티·정합성·시스템 동작)는 어느 행위자도 모른다.
 * 상태를 바꾸는 규칙은 core에만 두고, admin/user 서비스는 core 조각을 조합만 한다.
 */
@AnalyzeClasses(packages = "com.eventticketing", importOptions = ImportOption.DoNotIncludeTests.class)
class ActorBoundaryArchTest {

    @ArchTest
    static final ArchRule ADMIN_DOES_NOT_DEPEND_ON_USER = noClasses()
            .that().resideInAPackage("com.eventticketing.admin..")
            .should().dependOnClassesThat().resideInAPackage("com.eventticketing.user..")
            .because("admin과 user 진입점은 서로 독립이어야 한다");

    @ArchTest
    static final ArchRule USER_DOES_NOT_DEPEND_ON_ADMIN = noClasses()
            .that().resideInAPackage("com.eventticketing.user..")
            .should().dependOnClassesThat().resideInAPackage("com.eventticketing.admin..")
            .because("admin과 user 진입점은 서로 독립이어야 한다");

    @ArchTest
    static final ArchRule CORE_DOES_NOT_DEPEND_ON_ACTORS = noClasses()
            .that().resideInAPackage("com.eventticketing.core..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "com.eventticketing.admin..", "com.eventticketing.user..")
            .because("공유 커널은 행위자 진입점을 몰라야 한다");
}
