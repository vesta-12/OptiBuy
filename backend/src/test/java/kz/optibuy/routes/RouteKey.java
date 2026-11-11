package kz.optibuy.routes;

import org.springframework.http.HttpMethod;

public record RouteKey(HttpMethod method, String template) {

    @Override
    public String toString() {
        return method + " " + template;
    }
}
