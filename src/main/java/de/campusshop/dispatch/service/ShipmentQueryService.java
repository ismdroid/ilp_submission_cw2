package de.campusshop.dispatch.service;

import de.campusshop.dispatch.dto.ShipmentSummary;
import de.campusshop.dispatch.exception.ShipmentNotFoundException;
import de.campusshop.dispatch.mapper.ManifestMapper;
import de.campusshop.dispatch.model.ShipmentItem;
import de.campusshop.dispatch.repository.ManifestArchive;
import de.campusshop.dispatch.repository.ShipmentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.DeleteMapping;

import java.util.List;
import java.util.Optional;

/**
 * Read and delete operations on registered shipments. Unknown shipments end in
 * {@code ShipmentNotFoundException} (404).
 *
 * <p>TODO DONE (student): implement the four methods and document your deletion policy here — see
 * CW2 spec §2.1.
 *
 * Deletion policy: removes both the DynamoDB shipment item and the archived S3 manifest, returning 204 No Content
 */
@Service
public class ShipmentQueryService {

    private static final Logger log = LoggerFactory.getLogger(ShipmentQueryService.class);

    private final ShipmentRepository shipments;
    private final ManifestArchive archive;
    private final ManifestMapper mapper;

    public ShipmentQueryService(ShipmentRepository shipments, ManifestArchive archive, ManifestMapper mapper) {
        this.shipments = shipments;
        this.archive = archive;
        this.mapper = mapper;
    }

    public ShipmentSummary find(String shipmentRef) {
        // TODO: implement DONE
        Optional<ShipmentItem> itemOpt = shipments.get(shipmentRef);
        if (itemOpt.isPresent()) {
            ShipmentSummary summary = mapper.toSummary(itemOpt.get());
            return summary;
        }
        else {
            throw new ShipmentNotFoundException(shipmentRef);
        }
    }

    /** Oldest dispatchDate first. */
    public List<ShipmentSummary> listByCarrier(String carrierId) {
        // TODO: implement DONE
        List<ShipmentItem> items =  shipments.listByCarrier(carrierId);
        return items.stream()
                .map(mapper::toSummary)
                .toList();
    }

    /** The archived manifest bytes. */
    public byte[] manifest(String shipmentRef) {
        // TODO: implement DONE
        ShipmentItem item = shipments.get(shipmentRef)
                .orElseThrow(() -> new ShipmentNotFoundException(shipmentRef));
        return archive.fetch(item.manifestKey())
                .orElseThrow(() -> new ShipmentNotFoundException(shipmentRef));
    }

    public void delete(String shipmentRef) {
        // TODO: implement DELETE DONE
        ShipmentItem item = shipments.get(shipmentRef)
                .orElseThrow(() -> new ShipmentNotFoundException(shipmentRef));
        shipments.remove(shipmentRef);
        archive.remove(item.manifestKey());
        log.info("Deleted shipment and archive manifest shipmentRef={} manifestKey{}",
                shipmentRef, item.manifestKey());

        }
}
