package kz.optibuy.routes;

/** A request that is valid in every way but who sends it. {@code body} is null when the route takes none. */
public record RouteRequest(String uri, Object body) {

    public static RouteRequest of(String uri) {
        return new RouteRequest(uri, null);
    }

    public static RouteRequest of(String uri, Object body) {
        return new RouteRequest(uri, body);
    }

    String path() {
        int query = uri.indexOf('?');
        return query < 0 ? uri : uri.substring(0, query);
    }
}
