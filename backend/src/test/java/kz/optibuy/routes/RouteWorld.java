package kz.optibuy.routes;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpMethod;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.identity.MembershipRole;
import kz.optibuy.routes.RouteTransport.Answer;
import kz.optibuy.routes.RouteTransport.Csrf;
import kz.optibuy.routes.RouteTransport.Session;

/**
 * Made-up users and organizations for one check, all created through the public API. A fixture points at these
 * objects, and the positive control proves it did: a 404 here means access was refused, not that the object is missing.
 */
public final class RouteWorld {

    public static final String PASSWORD = "correct horse battery staple";

    /** A member of the organization, with their session. */
    record Member(Session session, UUID membershipId) {
    }

    final RouteTransport transport;
    /** The organization under test and its OWNER. */
    public final UUID organization;
    final Session owner;
    /** A member of the organization, for a route to remove. */
    public final UUID removableMembership;
    /** Owner of another organization, with every permission there and no relation to this one. */
    final Session outsider;
    public final UUID outsiderOrganization;
    /** Registered, in no organization. */
    public final String registeredEmail;

    private final Map<MembershipRole, Session> roles = new EnumMap<>(MembershipRole.class);
    private final String organizationName = "Route Org " + UUID.randomUUID();
    private final String outsiderOrganizationName = "Route Outsider Org " + UUID.randomUUID();
    private final String ownerEmail;
    private final String removableEmail;
    private final String outsiderEmail;

    public RouteWorld(RouteTransport transport) {
        this.transport = transport;
        ownerEmail = register();
        owner = logIn(ownerEmail);
        organization = createOrganization(owner, organizationName);
        roles.put(MembershipRole.OWNER, owner);
        removableEmail = register();
        removableMembership = addMember(removableEmail, MembershipRole.MEMBER);
        outsiderEmail = register();
        outsider = logIn(outsiderEmail);
        outsiderOrganization = createOrganization(outsider, outsiderOrganizationName);
        registeredEmail = register();
    }

    public static String uniqueEmail() {
        return "route-" + UUID.randomUUID() + "@example.com";
    }

    Session anonymous() {
        return transport.newSession();
    }

    /** Someone who has this role in the organization under test. */
    Session withRole(MembershipRole role) {
        return roles.computeIfAbsent(role, wanted -> newMember(wanted).session());
    }

    Member newMember(MembershipRole role) {
        String email = register();
        UUID membership = addMember(email, role);
        return new Member(logIn(email), membership);
    }

    void remove(Member member) {
        require(owner.call(HttpMethod.DELETE, "/api/organizations/" + organization + "/members/" + member.membershipId(), null, Csrf.VALID), 204);
    }

    /** What an outsider must not see. */
    Set<String> victimMarkers() {
        return Set.of(organization.toString(), organizationName, ownerEmail, removableEmail);
    }

    /** The same, for an answer that echoes the path it was asked about: everything but the id. */
    Set<String> victimNames() {
        return Set.of(organizationName, ownerEmail, removableEmail);
    }

    /** What a member of the organization under test must not see. */
    Set<String> outsiderMarkers() {
        return Set.of(outsiderOrganization.toString(), outsiderOrganizationName, outsiderEmail);
    }

    /** The version a real client would have read. Asked each time, so that a fixture never holds a stale one. */
    public long organizationVersion() {
        Answer answer = require(owner.call(HttpMethod.GET, "/api/organizations/" + organization, null, Csrf.VALID), 200);
        return ((Number) JsonPath.read(answer.body(), "$.version")).longValue();
    }

    private String register() {
        String email = uniqueEmail();
        require(transport.newSession().call(HttpMethod.POST, "/api/auth/register",
                Map.of("email", email, "password", PASSWORD, "displayName", "Route Check"), Csrf.VALID), 201);
        return email;
    }

    private Session logIn(String email) {
        Session session = transport.newSession();
        require(session.call(HttpMethod.POST, "/api/auth/login", Map.of("email", email, "password", PASSWORD), Csrf.VALID), 200);
        return session;
    }

    private UUID createOrganization(Session creator, String name) {
        Answer created = require(creator.call(HttpMethod.POST, "/api/organizations", Map.of("name", name, "type", "CAFE"), Csrf.VALID), 201);
        return UUID.fromString(JsonPath.read(created.body(), "$.id"));
    }

    private UUID addMember(String email, MembershipRole role) {
        Answer added = require(owner.call(HttpMethod.POST, "/api/organizations/" + organization + "/members",
                Map.of("email", email, "role", role.name()), Csrf.VALID), 201);
        return UUID.fromString(JsonPath.read(added.body(), "$.membershipId"));
    }

    /** A world that cannot be set up must stop the check, not turn into a false result. */
    private static Answer require(Answer answer, int status) {
        if (answer.status() != status) {
            throw new IllegalStateException("Could not set up the test data: expected " + status + ", got " + answer);
        }
        return answer;
    }
}
