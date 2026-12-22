package com.linkpulse.redirect.controller;

import com.linkpulse.link.entity.Link;
import com.linkpulse.link.repository.LinkRepository;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.service.OrganizationService;
import com.linkpulse.tenancy.service.WorkspaceService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;

/** Sends real HTTP requests to the running server and reads back the IP stored for the click. */
abstract class ClientIpTestSupport {

    @LocalServerPort
    private int port;

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private WorkspaceService workspaceService;

    @Autowired
    private LinkRepository linkRepository;

    @Autowired
    private JdbcTemplate jdbc;

    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

    /** Creates a link, opens it with the given X-Forwarded-For header, and returns the stored IP. */
    protected String clickAndReadStoredIp(String forwardedFor) throws Exception {
        Link link = createLink();

        HttpRequest.Builder request = HttpRequest.newBuilder(
                URI.create("http://127.0.0.1:" + port + "/" + link.getShortUrl()));
        if (forwardedFor != null) {
            request.header("X-Forwarded-For", forwardedFor);
        }
        HttpResponse<Void> response = http.send(request.build(), HttpResponse.BodyHandlers.discarding());

        if (response.statusCode() != 302) {
            throw new AssertionError("Expected a 302 redirect but got " + response.statusCode());
        }
        List<String> ips = jdbc.queryForList(
                "SELECT ip_address FROM link_clicks WHERE link_id = ?", String.class, link.getId());
        if (ips.size() != 1) {
            throw new AssertionError("Expected one stored click but found " + ips.size());
        }
        return ips.get(0);
    }

    private Link createLink() {
        Organization org = new Organization();
        org.setName("IP test");
        org.setCode("IP" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        organizationService.createOrganization(org);

        Link link = new Link();
        link.setOrganization(org);
        link.setWorkspace(workspaceService.defaultWorkspaceOf(org.getId()));
        link.setOriginalUrl("https://example.com");
        link.setShortUrl("ip-" + UUID.randomUUID().toString().substring(0, 8));
        link.setIsActive(true);
        return linkRepository.save(link);
    }
}
