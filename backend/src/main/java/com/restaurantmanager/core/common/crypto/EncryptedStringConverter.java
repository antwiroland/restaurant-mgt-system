package com.restaurantmanager.core.common.crypto;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.springframework.stereotype.Component;

/** Encrypts a string column at rest with {@link DataEncryptor}; entities see plain text. */
@Component
@Converter
public class EncryptedStringConverter implements AttributeConverter<String, String> {
    private final DataEncryptor encryptor;

    public EncryptedStringConverter(DataEncryptor encryptor) {
        this.encryptor = encryptor;
    }

    @Override
    public String convertToDatabaseColumn(String attribute) {
        return encryptor.encrypt(attribute);
    }

    @Override
    public String convertToEntityAttribute(String dbData) {
        return encryptor.decrypt(dbData);
    }
}
