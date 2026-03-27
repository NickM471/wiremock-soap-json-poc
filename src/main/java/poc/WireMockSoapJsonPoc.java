package poc;

import static com.github.tomakehurst.wiremock.client.WireMock.*;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

public class WireMockSoapJsonPoc {

    public static void main(String[] args) {
        int port = 8089;

        WireMockServer server = new WireMockServer(
            WireMockConfiguration.options()
                .port(port)
                .extensions(new SoapToJsonBridgeTransformer(port))
        );

        server.start();
        configureFor("localhost", port);

        // Mock JSON endpoint used as backend data source.
        server.stubFor(post(urlPathEqualTo("/api/v1/thirdparties/external-reference"))
            .withRequestBody(matchingJsonPath("$.externalSystemCode"))
            .withRequestBody(matchingJsonPath("$.externalId"))
            .willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody("""
                    {
                      "return": [
                        {
                          "type": "corporation",
                          "billingPreferences": {
                            "accountsReceivablePaymentMethod": "AA"
                          }
                        }
                      ]
                    }
                    """)));

        // Single SOAP gateway entry point for all SOAP operations.
        server.stubFor(post(urlPathEqualTo("/soap-gateway"))
            .withHeader("Content-Type", containing("xml"))
            .willReturn(aResponse().withTransformers("soap-to-json-bridge")));

        // Compatibility alias for existing tests/clients.
        server.stubFor(post(urlPathEqualTo("/thirdparty"))
          .withHeader("Content-Type", containing("xml"))
          .willReturn(aResponse().withTransformers("soap-to-json-bridge")));

        System.out.println("WireMock running on http://localhost:" + port);
        System.out.println("SOAP gateway endpoint: POST /soap-gateway");
        System.out.println("SOAP alias endpoint: POST /thirdparty");
        System.out.println("JSON endpoint: POST /api/v1/thirdparties/external-reference");

        Runtime.getRuntime().addShutdownHook(new Thread(server::stop));
    }
}
