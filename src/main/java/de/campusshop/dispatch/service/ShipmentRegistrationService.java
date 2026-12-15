package de.campusshop.dispatch.service;

import de.campusshop.dispatch.client.TariffClient;
import de.campusshop.dispatch.dto.DispatchManifest;
import de.campusshop.dispatch.dto.ParcelCharge;
import de.campusshop.dispatch.dto.ShipmentRecord;
import de.campusshop.dispatch.exception.DuplicateManifestException;
import de.campusshop.dispatch.mapper.ManifestMapper;
import de.campusshop.dispatch.model.RatedParcel;
import de.campusshop.dispatch.model.ShipmentItem;
import de.campusshop.dispatch.model.ShipmentState;
import de.campusshop.dispatch.model.Tariff;
import de.campusshop.dispatch.repository.ManifestArchive;
import de.campusshop.dispatch.repository.ShipmentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Registers a validated manifest. Dependencies are wired for you through constructor injection.
 *
 * <p>TODO [DONE] (student): implement {@link #register} in the order of CW2 spec §4.0 — duplicate check,
 * archive in S3, price every parcel, index in DynamoDB, and remove the archived object again if the
 * DynamoDB write fails.
 */
@Service
public class ShipmentRegistrationService {

    private static final Logger log = LoggerFactory.getLogger(ShipmentRegistrationService.class);

    private final ShipmentRepository shipments;
    private final ManifestArchive archive;
    private final TariffClient tariffClient;
    private final ChargeCalculator calculator;
    private final ManifestMapper mapper;
    private final Clock clock;

    public ShipmentRegistrationService(ShipmentRepository shipments, ManifestArchive archive, TariffClient tariffClient,
                                       ChargeCalculator calculator, ManifestMapper mapper, Clock clock) {
        this.shipments = shipments;
        this.archive = archive;
        this.tariffClient = tariffClient;
        this.calculator = calculator;
        this.mapper = mapper;
        this.clock = clock;
    }

    /**
     * @param manifest    the parsed and validated manifest
     * @param rawManifest the request body exactly as received; this is what goes to S3
     */
    public ShipmentRecord register(DispatchManifest manifest, byte[] rawManifest) {
        // TODO: implement [DONE]

        //Duplcate Chedck, throw duplicate manifest exception from exception package, duplicate_manifest
        if (shipments.manifestExists(manifest.manifestNo())){
            throw new DuplicateManifestException(manifest.manifestNo());
        }
        // generate new uuid shipmentref and build object key
        String shipmentRef = UUID.randomUUID().toString();
        String manifestKey = "manifests/" + manifest.carrier().carrierId() + "/" + shipmentRef + ".json";
        //archive raw bytes
        archive.archive(manifestKey, rawManifest);
    //price each parcel using tariffclient to find it and then chargecalculator to price it

        List<RatedParcel> parcels = new ArrayList<>();
        BigDecimal totalCharge = BigDecimal.ZERO;
        for (int i=0; i < manifest.parcels().size(); i++) {
            var parcelNo = (i + 1);
            var parcel = manifest.parcels().get(i);
            Optional<Tariff> tariffOpt = tariffClient.findTariff(parcel.tariffCode());
            if (tariffOpt.isPresent()) {
                BigDecimal charge = calculator.charge(tariffOpt.get(), parcel.weightKg());
                totalCharge = totalCharge.add(charge);
                parcels.add(new RatedParcel(parcelNo, parcel.tariffCode(), parcel.weightKg(), tariffOpt.get(), charge));
            } else {
                log.warn("Unrated parcel parcelNo={} tariffCode={} shipmentRef={}",
                        parcelNo, parcel.tariffCode(), shipmentRef);
                parcels.add(new RatedParcel(parcelNo, parcel.tariffCode(), parcel.weightKg(), null, null));
            }
        }
            Instant registeredAt = clock.instant();
            ShipmentItem item = new ShipmentItem(shipmentRef, manifest.manifestNo(), manifest.carrier().carrierId(),
                                                manifest.dispatchDate(),registeredAt, ShipmentState.REGISTERED,
                                                manifest.parcels().size(), totalCharge, manifestKey);
//Write to dynamoDB as its the summary , if it throws an exception use catch to remove the manifest key from S3
            //... log the cleanup and rethrow the exception 500? (so tis removed form S3)
            //return shipmentrecord 201 created
            try {
                shipments.put(item);
            }
            catch (RuntimeException ex) {
                log.error("DynamoDB write failed; removing archived manifest manifestKey={} shipmentRef={}",
                        manifestKey, shipmentRef, ex);
                archive.remove(manifestKey);
                throw ex;
            }

                log.info("Registered shipment shipmentRef={} manifestNo={}", shipmentRef, manifest.manifestNo());
                return mapper.toRecord(item, parcels);


        }

}
