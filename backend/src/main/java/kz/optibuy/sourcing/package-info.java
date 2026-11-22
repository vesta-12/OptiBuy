/**
 * Sourcing: a cafe looks for a supplier outside the platform ({@code D-36}, {@code docs/api/10-sourcing.md}).
 * <p>
 * <b>Owns:</b> the search requests of a cafe and their candidates (found by 2GIS and web search, private to the cafe, kept
 * {@code optibuy.sourcing.retention}), the mark "the cafe pressed write", the list of contacts that were already invited
 * (HMAC of the contact, never deleted) and the one anonymous invitation a supplier gets ten minutes after the first "write".
 * Found suppliers are not suppliers of the catalog and are never published.
 * <p>
 * <b>Exposes:</b> nothing: the module has a REST API only. No other module calls it.
 * <p>
 * <b>Inside:</b> {@code service.match} (query normalizer, lexicon, naive Bayes classifier of the category, no LLM) and
 * {@code service.source} (2GIS, web search, safe page fetcher with the SSRF guard, scoring). The classifier trains on
 * the lexicon and on {@code catalog.VerifiedProductNames}; the category of a request is resolved through
 * {@code reference.CategoryDirectory}.
 * <p>
 * <b>May depend on:</b> {@code identity}, {@code reference}, {@code catalog}, {@code shared}.
 */
@ApplicationModule(displayName = "Sourcing", allowedDependencies = {"identity", "reference", "catalog", "shared"})
package kz.optibuy.sourcing;

import org.springframework.modulith.ApplicationModule;
