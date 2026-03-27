# WireMock SOAP Gateway to JSON Bridge

This proof of concept provides a single SOAP entrypoint that dispatches by SOAP operation and bridges each operation to a mocked JSON endpoint.

## Endpoints

- SOAP gateway: `POST /soap-gateway`
- SOAP alias (backward compatibility): `POST /thirdparty`
- JSON mock (current operation): `POST /api/v1/thirdparties/external-reference`

## Current operation implemented

- `listThirdPartysForExternalReference`

## How dispatch works

1. SOAP request arrives at the gateway endpoint.
2. `SoapToJsonBridgeTransformer` extracts operation name from SOAP Body.
3. Dispatcher routes to the operation handler method.
4. Handler maps SOAP request fields to JSON request.
5. Handler calls mocked JSON endpoint.
6. Handler maps JSON response back into SOAP response envelope.

## Architecture diagram

```mermaid
flowchart LR
   client[SOAP Client]
   gatewayIn[/WireMock SOAP Gateway\n/soap-gateway or /thirdparty/]

   subgraph bridge[SoapToJsonBridgeTransformer]
      direction LR
      op[Extract operation name\nfrom SOAP Body]
      dispatch{Switch by operation}
      handler[listThirdPartysForExternalReference handler]
      mapReq[Map SOAP fields to JSON\nexternalSystemCode, externalId]
      mapResp[Map JSON field to SOAP\naccountsReceivablePaymentMethod]
      op --> dispatch --> handler --> mapReq --> mapResp
   end

   json[/WireMock JSON Stub\n/api/v1/thirdparties/external-reference/]
   gatewayOut[/WireMock SOAP Response/]
   response[SOAP XML response to client]
   fault[SOAP Fault]

   client -->|POST XML| gatewayIn --> op
   mapReq -->|POST JSON| json -->|200 JSON| mapResp -->|SOAP Envelope| gatewayOut --> response
   dispatch -->|unsupported operation| fault --> gatewayOut
```

## Add a new SOAP operation

1. Add a new private handler in `SoapToJsonBridgeTransformer`:
   - parse required SOAP fields (XPath by local-name)
   - build JSON request payload
   - call the JSON mock URL for that operation
   - map JSON to SOAP response envelope
2. Register operation in the dispatcher switch:
   - `case "operationName" -> handleOperationName(soapXml);`
3. Add corresponding JSON stub in `WireMockSoapJsonPoc`.
4. Add one sample SOAP request xml file for smoke testing.

## Run

```bash
mvn -q -f /Users/nicholsm/Repos/wiremock-soap-json-poc/pom.xml -DskipTests compile
mvn -q -f /Users/nicholsm/Repos/wiremock-soap-json-poc/pom.xml exec:java
```

## Smoke test

```bash
curl -s -i -X POST http://localhost:8089/soap-gateway \
  -H 'Content-Type: text/xml; charset=UTF-8' \
  --data-binary @/Users/nicholsm/Repos/wiremock-soap-json-poc/soap-request.xml
```
