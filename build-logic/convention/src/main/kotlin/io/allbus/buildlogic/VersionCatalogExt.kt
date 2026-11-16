package io.allbus.buildlogic

import org.gradle.api.Project
import org.gradle.api.artifacts.MinimalExternalModuleDependency
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.provider.Provider
import org.gradle.kotlin.dsl.DependencyHandlerScope
import org.gradle.kotlin.dsl.getByType

/** 消费方项目(或 build-logic 自身)的 libs 版本目录。 */
internal val Project.libs: VersionCatalog
    get() = extensions.getByType(VersionCatalogsExtension::class.java).named("libs")

/** 按目录别名取依赖坐标 Provider;别名不存在时给出可读错误。 */
internal fun VersionCatalog.dep(alias: String): Provider<MinimalExternalModuleDependency> =
    findLibrary(alias).orElseThrow {
        IllegalArgumentException("version catalog 中不存在依赖别名: $alias")
    }

/** 以 platform(BOM) 形态加入某配置。 */
internal fun DependencyHandlerScope.addPlatform(
    configuration: String,
    alias: String,
    catalog: VersionCatalog,
) {
    add(configuration, platform(catalog.dep(alias)))
}

internal fun DependencyHandlerScope.addDep(
    configuration: String,
    alias: String,
    catalog: VersionCatalog,
) {
    add(configuration, catalog.dep(alias))
}
