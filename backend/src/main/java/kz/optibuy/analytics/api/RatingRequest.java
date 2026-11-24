package kz.optibuy.analytics.api;

import jakarta.validation.constraints.NotNull;

import kz.optibuy.analytics.service.ProductAnalytics.AppRating;
import kz.optibuy.analytics.service.ProductAnalytics.RatingContext;

/** {@code {rating, comment?, context}}; the length of the comment is judged by the service after trimming. */
public record RatingRequest(@NotNull AppRating rating, String comment, @NotNull RatingContext context) {
}
