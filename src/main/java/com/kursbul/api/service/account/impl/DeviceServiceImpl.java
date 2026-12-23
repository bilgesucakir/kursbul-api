package com.kursbul.api.service.account.impl;

import com.kursbul.api.config.PushProperties;
import com.kursbul.api.dto.account.DeviceRequest;
import com.kursbul.api.dto.account.DeviceResponse;
import com.kursbul.api.entity.account.DeviceTokenEntity;
import com.kursbul.api.entity.account.enums.DevicePlatform;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.account.DeviceTokenRepository;
import com.kursbul.api.service.account.DeviceService;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DeviceServiceImpl implements DeviceService {

    private final DeviceTokenRepository devices;
    private final AccountRepository accounts;
    private final PushProperties props;
    private final Clock clock;

    public DeviceServiceImpl(DeviceTokenRepository devices, AccountRepository accounts, PushProperties props, Clock clock) {
        this.devices = devices;
        this.accounts = accounts;
        this.props = props;
        this.clock = clock;
    }

    @Override
    @Transactional
    public DeviceResponse register(UUID accountId, DeviceRequest req) {
        if (req.platform() == DevicePlatform.WEB) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNSUPPORTED_PLATFORM", "Browser push is not offered.");
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        DeviceTokenEntity d = devices.findByToken(req.token()).orElseGet(DeviceTokenEntity::new);
        boolean isNew = d.getId() == null || !d.getAccount().getId().equals(accountId);
        if (isNew) {
            List<DeviceTokenEntity> own = devices.findOfAccountOldestFirst(accountId);
            for (int i = 0; i <= own.size() - Math.max(1, props.maxDevicesPerAccount()); i++) {
                devices.delete(own.get(i));
            }
        }
        d.setAccount(accounts.getReferenceById(accountId));
        d.setPlatform(req.platform());
        d.setToken(req.token());
        d.setLastSeenAt(now);
        d = devices.saveAndFlush(d);
        return response(d);
    }

    @Override
    @Transactional
    public void remove(UUID accountId, UUID deviceId) {
        DeviceTokenEntity d = devices.findByIdAndAccount_Id(deviceId, accountId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "DEVICE_NOT_FOUND", "Device not found."));
        devices.delete(d);
    }

    private static DeviceResponse response(DeviceTokenEntity d) {
        return new DeviceResponse(d.getId(), d.getPlatform(), d.getLastSeenAt(), d.getCreatedAt());
    }
}
