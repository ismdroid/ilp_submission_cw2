package de.campusshop.dispatch.service;

import de.campusshop.dispatch.client.TariffClient;
import de.campusshop.dispatch.dto.CarrierDto;
import de.campusshop.dispatch.dto.DispatchManifest;
import de.campusshop.dispatch.dto.ParcelDto;
import de.campusshop.dispatch.dto.ShipmentRecord;
import de.campusshop.dispatch.exception.DuplicateManifestException;
import de.campusshop.dispatch.mapper.ManifestMapper;
import de.campusshop.dispatch.model.Rating;
import de.campusshop.dispatch.model.Tariff;
import de.campusshop.dispatch.repository.ManifestArchive;
import de.campusshop.dispatch.repository.ShipmentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link ShipmentRegistrationService} with <b>mocked</b> repository, archive and
 * tariff client. Cover the success path, the UNRATED path, the duplicate path and the clean-up when
 * the DynamoDB write fails. The mocks are wired for you below.
 */
@ExtendWith(MockitoExtension.class)
class ShipmentRegistrationServiceTest {

    @Mock
    private ShipmentRepository shipments;
    @Mock
    private ManifestArchive archive;
    @Mock
    private TariffClient tariffClient;

    private ShipmentRegistrationService service;

    private final Clock clock = Clock.fixed(Instant.parse("2026-11-20T09:15:00Z"), ZoneOffset.UTC);

    @BeforeEach
    void setUp() {
        service = new ShipmentRegistrationService(shipments, archive, tariffClient, new ChargeCalculator(),
                new ManifestMapper(), clock);
    }

    @Test
    void registersArchivesAndIndexesAShipment() {
        // TODO: stub tariffClient.findTariff(...), call register(...), assert the charges, the total and
        //       that archive.archive(...) and shipments.put(...) were called
        Tariff t1 = new Tariff("TRF-1", "Cheese Factory", new BigDecimal("1.75"), new BigDecimal("0.25"), new BigDecimal("0.05"));
        Tariff t2 = new Tariff("TRF-2", "Tax Evasion", new BigDecimal("4.02"), new BigDecimal("0.5"), new BigDecimal("0.01"));

        when(tariffClient.findTariff("TRF-1")).thenReturn(Optional.of(t1));
        when(tariffClient.findTariff("TRF-2")).thenReturn(Optional.of(t2));

        List<ParcelDto> parcels = new ArrayList<ParcelDto>();
        parcels.add(new ParcelDto("TRF-1", new BigDecimal("45.2")));
        parcels.add(new ParcelDto("TRF-2", new BigDecimal("1.2")));
        parcels.add(new ParcelDto("TRF-1", new BigDecimal("14")));
        byte[] raw = new byte[] {};
        ShipmentRecord record =  service.register(new DispatchManifest("1"
                ,new CarrierDto("1", "Carl", "carl@email.com"),
                LocalDate.now(), "Mars",
                parcels), raw);

        BigDecimal charge1 = correctCharge(t1.baseFee(), t1.pricePerKg(), parcels.get(0).weightKg(), t1.fuelSurchargeRate());
        BigDecimal charge2 = correctCharge(t2.baseFee(), t2.pricePerKg(), parcels.get(1).weightKg(), t2.fuelSurchargeRate());
        BigDecimal charge3 = correctCharge(t1.baseFee(), t1.pricePerKg(), parcels.get(2).weightKg(), t1.fuelSurchargeRate());

        assert Objects.equals(record.parcels().get(0).charge(), charge1);
        assert Objects.equals(record.parcels().get(1).charge(), charge2);
        assert Objects.equals(record.parcels().get(2).charge(), charge3);
        assert Objects.equals(record.totalCharge(), charge1.add(charge2).add(charge3));

        verify(archive, times(1)).archive(any(), any());
        verify(archive, never()).remove(any());
        verify(shipments, times(1)).put(any());
    }

    @Test
    void unknownTariffLeavesTheParcelUnrated() {
        // TODO: make tariffClient.findTariff(...) return Optional.empty() for one parcel and assert it is
        //       UNRATED, still counted in parcelCount and left out of totalCharge
        // TODO: stub tariffClient.findTariff(...), call register(...), assert the charges, the total and
        //       that archive.archive(...) and shipments.put(...) were called
        Tariff t1 = new Tariff("TRF-1", "Cheese Factory", new BigDecimal("1.75"), new BigDecimal("0.25"), new BigDecimal("0.05"));

        when(tariffClient.findTariff("TRF-1")).thenReturn(Optional.of(t1));
        when(tariffClient.findTariff("TRF-2")).thenReturn(Optional.empty());

        List<ParcelDto> parcels = new ArrayList<ParcelDto>();
        parcels.add(new ParcelDto("TRF-1", new BigDecimal("45.2")));
        parcels.add(new ParcelDto("TRF-2", new BigDecimal("1.2")));
        parcels.add(new ParcelDto("TRF-1", new BigDecimal("14")));
        byte[] raw = new byte[] {};
        ShipmentRecord record =  service.register(new DispatchManifest("1"
                ,new CarrierDto("1", "Carl", "carl@email.com"),
                LocalDate.now(), "Mars",
                parcels), raw);

        BigDecimal charge1 = correctCharge(t1.baseFee(), t1.pricePerKg(), parcels.get(0).weightKg(), t1.fuelSurchargeRate());
        BigDecimal charge3 = correctCharge(t1.baseFee(), t1.pricePerKg(), parcels.get(2).weightKg(), t1.fuelSurchargeRate());

        assert Objects.equals(record.parcels().get(1).rating(), Rating.UNRATED);
        assert Objects.equals(record.totalCharge(), charge1.add(charge3));
        assert Objects.equals(record.parcelCount(), 3);

        verify(archive, times(1)).archive(any(), any());
        verify(archive, never()).remove(any());
        verify(shipments, times(1)).put(any());
    }

    @Test
    void duplicateManifestIsRejectedBeforeAnythingIsWritten() {
        // TODO: stub shipments.manifestExists(...) = true, expect DuplicateManifestException and verify
        //       that nothing was archived or put

        List<ParcelDto> parcels = new ArrayList<ParcelDto>();
        parcels.add(new ParcelDto("TRF-1", new BigDecimal("45.2")));
        parcels.add(new ParcelDto("TRF-2", new BigDecimal("1.2")));
        parcels.add(new ParcelDto("TRF-1", new BigDecimal("14")));
        byte[] raw = new byte[] {};

        boolean duplicateCheck = false;
        when(shipments.manifestExists(any())).thenReturn(true);
        try {
            ShipmentRecord record =  service.register(new DispatchManifest("1"
                    ,new CarrierDto("1", "Carl", "carl@email.com"),
                    LocalDate.now(), "Mars",
                    parcels), raw);
        } catch (DuplicateManifestException e) {
            duplicateCheck = true;
        }

        assert duplicateCheck;
        verify(archive, never()).archive(any(), any());
        verify(shipments, never()).put(any());
    }

    @Test
    void failedIndexWriteRemovesTheArchivedManifest() {
        // TODO: make shipments.put(...) throw and verify archive.remove(...) with the archived key
        Tariff t1 = new Tariff("TRF-1", "Cheese Factory", new BigDecimal("1.75"), new BigDecimal("0.25"), new BigDecimal("0.05"));
        Tariff t2 = new Tariff("TRF-2", "Tax Evasion", new BigDecimal("4.02"), new BigDecimal("0.5"), new BigDecimal("0.01"));

        when(tariffClient.findTariff("TRF-1")).thenReturn(Optional.of(t1));
        when(tariffClient.findTariff("TRF-2")).thenReturn(Optional.of(t2));
        willThrow(new RuntimeException()).given(shipments).put(any());

        List<ParcelDto> parcels = new ArrayList<ParcelDto>();
        parcels.add(new ParcelDto("TRF-1", new BigDecimal("45.2")));
        parcels.add(new ParcelDto("TRF-2", new BigDecimal("1.2")));
        parcels.add(new ParcelDto("TRF-1", new BigDecimal("14")));
        byte[] raw = new byte[] {};
        boolean errorThrown = false;
        try {
            ShipmentRecord record = service.register(new DispatchManifest("1"
                    , new CarrierDto("1", "Carl", "carl@email.com"),
                    LocalDate.now(), "Mars",
                    parcels), raw);
        } catch (RuntimeException e) {
            errorThrown = true;
        }

        assert errorThrown;
        verify(archive, times(1)).archive(any(), any());
        verify(archive, times(1)).remove(any());
        verify(shipments, times(1)).put(any());
    }

    BigDecimal correctCharge(BigDecimal baseFee, BigDecimal perKg, BigDecimal weight, BigDecimal fuelCharge) {
        return baseFee.add((perKg.multiply(weight))).multiply((BigDecimal.ONE.add(fuelCharge))).setScale(2, RoundingMode.HALF_UP);
    }
}
