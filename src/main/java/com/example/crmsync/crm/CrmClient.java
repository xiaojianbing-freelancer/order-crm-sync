package com.example.crmsync.crm;

import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Component
public class CrmClient {

    public record DealResponse(String id, String stage) {
    }

    private final RestClient http;

    public CrmClient(RestClient crmRestClient) {
        this.http = crmRestClient;
    }

    /**
     * Idempotent upsert keyed by our external id. The Idempotency-Key header lets CRMs that support it
     * (HubSpot, Stripe-style APIs) de-duplicate a retried request whose first response was lost.
     */
    public DealResponse upsertDeal(String externalId, String jsonPayload, String idempotencyKey) {
        try {
            DealResponse body = http.put()
                    .uri("/crm/v1/deals/{externalId}", externalId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("Idempotency-Key", idempotencyKey)
                    .body(jsonPayload)
                    .retrieve()
                    .body(DealResponse.class);
            if (body == null || body.id() == null) {
                throw new CrmException("CRM returned no deal id", true, null);
            }
            return body;
        } catch (RestClientResponseException e) {
            HttpStatusCode code = e.getStatusCode();
            boolean retryable = code.is5xxServerError() || code.value() == 429;
            throw new CrmException("CRM HTTP " + code.value() + ": " + e.getResponseBodyAsString(), retryable, e);
        } catch (ResourceAccessException e) {
            throw new CrmException("CRM unreachable: " + e.getMessage(), true, e);
        }
    }
}
