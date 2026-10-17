package com.oakebase.customer.api.view;

import java.math.BigDecimal;

/**
 * Where to go to reach a customer (core plan 31): the map point of the customer's best address for a delivery - the
 * default shipping address, else the default address, else a shipping address, else any address that has one.
 * Coordinates only; the link that opens a maps app is the web's to build.
 */
public record DeliveryPointView(BigDecimal latitude, BigDecimal longitude) {
}
