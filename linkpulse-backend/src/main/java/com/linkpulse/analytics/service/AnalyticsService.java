package com.linkpulse.analytics.service;

import com.linkpulse.analytics.dto.ClickStatsDTO;
import com.linkpulse.analytics.dto.LinkAnalyticsDTO;
import com.linkpulse.analytics.entity.LinkClick;
import com.linkpulse.analytics.repository.LinkClickRepository;
import com.linkpulse.link.entity.Link;
import com.linkpulse.link.repository.LinkRepository;
import com.linkpulse.shared.config.AppProperties;
import com.linkpulse.shared.exception.NotFoundException;
import com.linkpulse.tenancy.service.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AnalyticsService {

    private final LinkClickRepository linkClickRepository;
    private final LinkRepository linkRepository;
    private final AppProperties appProperties;

    @Transactional
    public void recordClick(Link link, String ip, String country, String city, String device, String browser, String referrer) {
        LinkClick click = new LinkClick();
        click.setLink(link);
        click.setIpAddress(ip != null ? ip : "127.0.0.1");
        click.setCountry(country != null ? country : "Unknown");
        click.setCity(city != null ? city : "Unknown");
        click.setDeviceType(device != null ? device : "Desktop");
        click.setBrowser(browser != null ? browser : "Chrome");
        click.setReferrer(referrer != null && !referrer.isBlank() ? referrer : "Direct");
        click.setClickedAt(Instant.now());

        linkClickRepository.save(click);
    }

    @Transactional(readOnly = true)
    public LinkAnalyticsDTO getAnalyticsForLink(UUID linkId, TenantContext tenant) {
        Link link = linkRepository.findByIdAndWorkspaceId(linkId, tenant.workspaceId())
                .orElseThrow(() -> new NotFoundException("Link not found with id: " + linkId));

        long totalClicks = linkClickRepository.countByLinkId(linkId);
        long uniqueVisitors = linkClickRepository.countUniqueVisitorsByLinkId(linkId);

        List<ClickStatsDTO> countries = mapRawStats(linkClickRepository.getCountryStatsRaw(linkId));
        List<ClickStatsDTO> devices = mapRawStats(linkClickRepository.getDeviceStatsRaw(linkId));
        List<ClickStatsDTO> browsers = mapRawStats(linkClickRepository.getBrowserStatsRaw(linkId));
        List<ClickStatsDTO> referrers = mapRawStats(linkClickRepository.getReferrerStatsRaw(linkId));

        return LinkAnalyticsDTO.builder()
                .linkId(link.getId())
                .shortUrl(appProperties.shortLinkFor(link.getShortUrl()))
                .originalUrl(link.getOriginalUrl())
                .totalClicks(totalClicks)
                .uniqueVisitors(uniqueVisitors)
                .topCountries(countries)
                .deviceBreakdown(devices)
                .browserBreakdown(browsers)
                .referrerBreakdown(referrers)
                .clicksOverTime(new ArrayList<>())
                .build();
    }

    private List<ClickStatsDTO> mapRawStats(List<Object[]> rawList) {
        List<ClickStatsDTO> result = new ArrayList<>();
        if (rawList != null) {
            for (Object[] row : rawList) {
                String label = row[0] != null ? row[0].toString() : "Unknown";
                Long count = row[1] != null ? ((Number) row[1]).longValue() : 0L;
                result.add(new ClickStatsDTO(label, count));
            }
        }
        return result;
    }
}
