package io.github.aachar0.inventoryapi;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The extra protection and the shop door: registration is closed, wrong passwords lock a username for a while,
 * and the shop's SERVICE account can reach only /api/sync. A repeated reference never changes stock twice.
 * Registration is NOT opened here on purpose: that is the real default.
 */
@SpringBootTest(properties = {
        "app.jwt.secret=test-secret-test-secret-test-secret-1234",
        "app.seed.admin-password=Admin#Test-12345",
        "app.service.password=Service#Test-Password-123456"
})
class ShopSyncTest {

    private static final String ADMIN_PASSWORD = "Admin#Test-12345";
    private static final String SERVICE_PASSWORD = "Service#Test-Password-123456";

    @Autowired
    WebApplicationContext context;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void registrationIsClosedByDefault() throws Exception {
        mvc.perform(json(post("/api/auth/register"),
                        "{\"username\":\"nobody\",\"email\":\"nobody@example.com\",\"password\":\"a-long-password-here\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void manyWrongPasswordsPauseThatUsername() throws Exception {
        String body = "{\"username\":\"lock.me\",\"password\":\"wrong-password-1\"}";
        for (int i = 0; i < 8; i++) {
            mvc.perform(json(post("/api/auth/login"), body)).andExpect(status().isUnauthorized());
        }
        mvc.perform(json(post("/api/auth/login"), body)).andExpect(status().isTooManyRequests());
    }

    @Test
    void shopAccountReachesOnlyTheSyncDoorsAndEveryReferenceCountsOnce() throws Exception {
        String suffix = Long.toString(System.nanoTime());
        String admin = login("admin", ADMIN_PASSWORD);
        String shop = login("shop-service", SERVICE_PASSWORD);

        String categoryBody = mvc.perform(auth(json(post("/api/categories"), "{\"name\":\"Sync-" + suffix + "\"}"), admin))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long categoryId = ((Number) JsonPath.read(categoryBody, "$.id")).longValue();
        String sku = "SYNC-" + suffix;
        String productBody = mvc.perform(auth(json(post("/api/products"),
                        "{\"sku\":\"" + sku + "\",\"name\":\"Sync item\",\"price\":10.00,\"quantity\":10,\"reorderLevel\":2,"
                                + "\"categoryId\":" + categoryId + "}"), admin))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long productId = ((Number) JsonPath.read(productBody, "$.id")).longValue();

        // The shop's account is not a person: the normal endpoints are closed to it.
        mvc.perform(auth(get("/api/products"), shop)).andExpect(status().isForbidden());
        mvc.perform(auth(json(post("/api/products/" + productId + "/movements"), "{\"type\":\"OUT\",\"quantity\":1}"), shop))
                .andExpect(status().isForbidden());

        // A sale: 10 -> 9. Sending the same reference again changes nothing and gives the same answer.
        String sale = "{\"sku\":\"" + sku + "\",\"type\":\"OUT\",\"quantity\":1,\"note\":\"Order\",\"reference\":\"a2a-" + suffix + "\"}";
        mvc.perform(auth(json(post("/api/sync/movements"), sale), shop))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultingQuantity").value(9))
                .andExpect(jsonPath("$.createdBy").value("shop-service"));
        mvc.perform(auth(json(post("/api/sync/movements"), sale), shop))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultingQuantity").value(9));
        mvc.perform(auth(get("/api/products/" + productId), admin)).andExpect(jsonPath("$.quantity").value(9));

        // The same reference for a different change is refused. A reference is required. An unknown SKU is 404.
        mvc.perform(auth(json(post("/api/sync/movements"), sale.replace("\"quantity\":1", "\"quantity\":2")), shop))
                .andExpect(status().isConflict());
        mvc.perform(auth(json(post("/api/sync/movements"), "{\"sku\":\"" + sku + "\",\"type\":\"OUT\",\"quantity\":1}"), shop))
                .andExpect(status().isBadRequest());
        mvc.perform(auth(json(post("/api/sync/movements"),
                        "{\"sku\":\"NOPE-" + suffix + "\",\"type\":\"OUT\",\"quantity\":1,\"reference\":\"x-" + suffix + "\"}"), shop))
                .andExpect(status().isNotFound());

        // Not enough stock is still refused (409) and nothing is saved.
        mvc.perform(auth(json(post("/api/sync/movements"),
                        "{\"sku\":\"" + sku + "\",\"type\":\"OUT\",\"quantity\":500,\"reference\":\"big-" + suffix + "\"}"), shop))
                .andExpect(status().isConflict());

        // What changed? The product is listed; reading on from "next" finds nothing new.
        MvcResult changes = mvc.perform(auth(get("/api/sync/changes?size=200"), shop))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].sku", hasItem(sku)))
                .andReturn();
        String next = JsonPath.read(changes.getResponse().getContentAsString(), "$.next");
        mvc.perform(auth(get("/api/sync/changes?after=" + next), shop))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.next").value(next));
        mvc.perform(auth(get("/api/sync/changes?after=garbage"), shop)).andExpect(status().isBadRequest());

        // The live stock check the shop makes before it takes a payment.
        mvc.perform(auth(get("/api/sync/stock/" + sku), shop)).andExpect(status().isOk()).andExpect(jsonPath("$.sku").value(sku));
        mvc.perform(auth(get("/api/sync/stock/NO-SUCH-SKU"), shop)).andExpect(status().isNotFound());

        // The list the shop shows in its code drop-down.
        mvc.perform(auth(get("/api/sync/catalog"), shop))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.sku == '" + sku + "')].name").isNotEmpty())
                .andExpect(jsonPath("$.more").value(false));
    }

    private String login(String username, String password) throws Exception {
        MvcResult result = mvc.perform(json(post("/api/auth/login"),
                        "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.token");
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder builder, String body) {
        return builder.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder builder, String token) {
        return builder.header("Authorization", "Bearer " + token);
    }
}
