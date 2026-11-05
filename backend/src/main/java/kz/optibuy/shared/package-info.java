/**
 * Cross-cutting building blocks shared by all business modules: the unified error format
 * ({@code shared.api}), pagination, the {@link kz.optibuy.shared.money.Money} value type and the
 * security configuration ({@code shared.security}). The language of a response and its texts are in
 * {@code shared.i18n}, units, packages and prices in {@code shared.measure}.
 * <p>
 * This is an <em>open</em> module: every business module may use its types. In return it must stay
 * free of business knowledge and must never depend on another module (no allowed dependencies).
 */
@ApplicationModule(displayName = "Shared kernel", type = ApplicationModule.Type.OPEN, allowedDependencies = {})
package kz.optibuy.shared;

import org.springframework.modulith.ApplicationModule;
