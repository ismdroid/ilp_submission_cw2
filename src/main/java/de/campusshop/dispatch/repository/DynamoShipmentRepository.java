package de.campusshop.dispatch.repository;

import de.campusshop.dispatch.config.DispatchProperties;
import de.campusshop.dispatch.model.ShipmentItem;
import de.campusshop.dispatch.model.ShipmentState;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * DynamoDB implementation of {@link ShipmentRepository}. The table and both GSIs are pre-created by
 * the environment; never create them here. Use {@code GetItem} and {@code Query} only — no
 * {@code Scan}.
 *
 * <ul>
 *   <li>partition key {@code shipmentRef};</li>
 *   <li>{@code manifest-index}: partition key {@code manifestNo} (duplicate check);</li>
 *   <li>{@code carrier-dispatch-index}: partition key {@code carrierId}, sort key {@code dispatchDate}.</li>
 * </ul>
 *
 * <p>TODO DONE (student): implement the five methods — see CW2 spec §4.2 and Appendix D.
 */
@Repository
@Profile("!inmemory")
public class DynamoShipmentRepository implements ShipmentRepository {

    static final String MANIFEST_INDEX = "manifest-index";
    static final String CARRIER_DISPATCH_INDEX = "carrier-dispatch-index";

    private final DynamoDbClient dynamo;
    private final String table;

    public DynamoShipmentRepository(DynamoDbClient dynamo, DispatchProperties properties) {
        this.dynamo = dynamo;
        this.table = properties.shipments().table();
    }

    @Override
    public void put(ShipmentItem item) {
        // TODO DONE : implement (PutItem; write totalCharge with toPlainString())

        Map<String, AttributeValue> itemValues = Map.of(
                "shipmentRef", AttributeValue.fromS(item.shipmentRef()),
                        "manifestNo", AttributeValue.fromS(item.manifestNo()),
                        "carrierId", AttributeValue.fromS(item.carrierId()),
                        "dispatchDate", AttributeValue.fromS(item.dispatchDate().toString()),
                        "registeredAt", AttributeValue.fromS(item.registeredAt().toString()),
                        "state", AttributeValue.fromS(item.state().name()),
                        "parcelCount", AttributeValue.fromN(Integer.toString(item.parcelCount())),
                        "totalCharge", AttributeValue.fromN(item.totalCharge().toPlainString()),
                        "manifestKey", AttributeValue.fromS(item.manifestKey()));
        dynamo.putItem(PutItemRequest
                .builder()
                .tableName(table)
                .item(itemValues)
                .build());

    }

    @Override
    public Optional<ShipmentItem> get(String shipmentRef) {
        // TODO DONE : implement (GetItem) (DONE)

        Map<String, AttributeValue> item =
                dynamo.getItem(GetItemRequest
                .builder().consistentRead(true)
                .tableName(table)
                .key(Map.of("shipmentRef", AttributeValue.fromS(shipmentRef)))
                .build())
                .item();

        return (item == null || item.isEmpty()) ? Optional.empty() : Optional.of(toShipment(item));
    }

    @Override
    public boolean manifestExists(String manifestNo) {
        // TODO DONE : implement (Query on manifest-index) (DONE)
        QueryResponse response =  dynamo.query(QueryRequest.builder()
                        .tableName(table)
                        .indexName("manifest-index")
                        .keyConditionExpression("manifestNo = :m")
                        .expressionAttributeValues(Map.of(":m", AttributeValue.fromS(manifestNo)))
                        .build());

        return !response.items().isEmpty();
    }

    @Override
    public List<ShipmentItem> listByCarrier(String carrierId) {
        // TODO DONE : implement (Query on carrier-dispatch-index, oldest dispatchDate first) (DONE)
        QueryRequest request = QueryRequest.builder()
                        .tableName(table)
                        .indexName("carrier-dispatch-index")
                        .keyConditionExpression("carrierId = :c")
                        .expressionAttributeValues(Map.of(":c", AttributeValue.fromS(carrierId)))
                        .scanIndexForward(true)
                        .build();

        return dynamo.queryPaginator(request)
                .items()
                .stream()
                .map(this::toShipment)
                .toList();}

    @Override
    public void remove(String shipmentRef) {
        // TODO DONE : implement (DeleteItem)
          dynamo.deleteItem(DeleteItemRequest
                        .builder()
                        .tableName(table)
                        .key(Map.of("shipmentRef", AttributeValue.fromS(shipmentRef)))
                        .build());
    }

    private ShipmentItem toShipment(Map<String, AttributeValue> item) {
        return new ShipmentItem(
                item.get("shipmentRef").s(),
                item.get("manifestNo").s(),
                item.get("carrierId").s(),
                LocalDate.parse(item.get("dispatchDate").s()),
                Instant.parse(item.get("registeredAt").s()),
                ShipmentState.valueOf(item.get("state").s()),
                Integer.parseInt(item.get("parcelCount").n()),
                new BigDecimal(item.get("totalCharge").n()),
                item.get("manifestKey").s()
        );
    }
}
