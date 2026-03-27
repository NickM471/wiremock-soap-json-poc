package poc;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.common.FileSource;
import com.github.tomakehurst.wiremock.extension.Parameters;
import com.github.tomakehurst.wiremock.extension.ResponseDefinitionTransformer;
import com.github.tomakehurst.wiremock.http.Request;
import com.github.tomakehurst.wiremock.http.ResponseDefinition;
import java.io.StringReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import org.xml.sax.InputSource;

public class SoapToJsonBridgeTransformer extends ResponseDefinitionTransformer {

    private final int port;
    private final HttpClient httpClient = HttpClient.newHttpClient();

    public SoapToJsonBridgeTransformer(int port) {
        this.port = port;
    }

    @Override
    public String getName() {
        return "soap-to-json-bridge";
    }

    @Override
    public boolean applyGlobally() {
        return false;
    }

    @Override
    public ResponseDefinition transform(
        Request request,
        ResponseDefinition responseDefinition,
        FileSource files,
        Parameters parameters
    ) {
        try {
            String soapXml = request.getBodyAsString();

            String operationName = extractSoapOperationName(soapXml);
            if (operationName.isBlank()) {
                return soapFault("SOAP body operation not found");
            }

            return switch (operationName) {
                case "listThirdPartysForExternalReference" ->
                    handleListThirdPartysForExternalReference(soapXml);
                default -> soapFault("Unsupported SOAP operation: " + operationName);
            };

        } catch (Exception e) {
            return soapFault("Bridge failed: " + e.getMessage());
        }
    }

    private ResponseDefinition handleListThirdPartysForExternalReference(String soapXml) {
        try {
            String externalSystemCode = extractByLocalName(soapXml, "externalSystemCode");
            String externalId = extractByLocalName(soapXml, "externalId");

            String jsonRequest = "{\"externalSystemCode\":\"" + jsonEscape(externalSystemCode)
                + "\",\"externalId\":\"" + jsonEscape(externalId) + "\"}";

            HttpRequest jsonHttpRequest = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/v1/thirdparties/external-reference"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonRequest))
                .build();

            HttpResponse<String> jsonHttpResponse = httpClient.send(
                jsonHttpRequest,
                HttpResponse.BodyHandlers.ofString()
            );

            if (jsonHttpResponse.statusCode() != 200) {
                return soapFault("JSON mock returned status " + jsonHttpResponse.statusCode());
            }

            String paymentMethod = extractJsonField(
                jsonHttpResponse.body(),
                "accountsReceivablePaymentMethod"
            );

            if (paymentMethod.isBlank()) {
                return soapFault("accountsReceivablePaymentMethod missing from JSON response");
            }

            String soapResponse = """
                <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                                  xmlns:ns0="http://ws.chpconsulting.com/alfa/thirdparty/v1/thirdparty"
                                  xmlns:thir="http://ws.chpconsulting.com/alfa/thirdparty/v1"
                                  xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
                  <soapenv:Header/>
                  <soapenv:Body>
                    <ns0:listThirdPartysForExternalReferenceResponse>
                      <return xsi:type="thir:corporation">
                        <thir:billingPreferences>
                          <thir:accountsReceivablePaymentMethod>%s</thir:accountsReceivablePaymentMethod>
                        </thir:billingPreferences>
                      </return>
                    </ns0:listThirdPartysForExternalReferenceResponse>
                  </soapenv:Body>
                </soapenv:Envelope>
                """.formatted(escapeXml(paymentMethod));

            return ResponseDefinitionBuilder.responseDefinition()
                .withStatus(200)
                .withHeader("Content-Type", "text/xml; charset=UTF-8")
                .withBody(soapResponse)
                .build();
        } catch (Exception e) {
            return soapFault("listThirdPartysForExternalReference failed: " + e.getMessage());
        }
    }

    private String extractSoapOperationName(String xml) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        var doc = dbf.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));

        XPath xpath = XPathFactory.newInstance().newXPath();
        String expr = "local-name(/*[local-name()='Envelope']/*[local-name()='Body']/*[1])";
        String value = (String) xpath.evaluate(expr, doc, XPathConstants.STRING);
        return value == null ? "" : value.trim();
    }

    private String extractByLocalName(String xml, String localName) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        var doc = dbf.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));

        XPath xpath = XPathFactory.newInstance().newXPath();
        String expr = "//*[local-name()='" + localName + "']/text()";
        String value = (String) xpath.evaluate(expr, doc, XPathConstants.STRING);
        return value == null ? "" : value.trim();
    }

    private ResponseDefinition soapFault(String message) {
        String body = """
            <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/">
              <soapenv:Body>
                <soapenv:Fault>
                  <faultcode>soapenv:Server</faultcode>
                  <faultstring>%s</faultstring>
                </soapenv:Fault>
              </soapenv:Body>
            </soapenv:Envelope>
            """.formatted(escapeXml(message));

        return ResponseDefinitionBuilder.responseDefinition()
            .withStatus(500)
            .withHeader("Content-Type", "text/xml; charset=UTF-8")
            .withBody(body)
            .build();
    }

    private String escapeXml(String input) {
        return input
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;");
    }

    private String jsonEscape(String input) {
        return input
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t");
    }

    private String extractJsonField(String json, String fieldName) {
        String key = "\"" + fieldName + "\"";
        int keyIndex = json.indexOf(key);
        if (keyIndex < 0) {
            return "";
        }
        int colonIndex = json.indexOf(':', keyIndex + key.length());
        if (colonIndex < 0) {
            return "";
        }
        int quoteStart = json.indexOf('"', colonIndex + 1);
        if (quoteStart < 0) {
            return "";
        }
        int quoteEnd = json.indexOf('"', quoteStart + 1);
        if (quoteEnd < 0) {
            return "";
        }
        return json.substring(quoteStart + 1, quoteEnd);
    }
}
