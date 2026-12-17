package org.unipod.unipoderpbackend.service.booking;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(BookingPaymentConfig.class)
public class BookingPaymentConfiguration {}