package com.oakebase.sales.internal.web;

import com.oakebase.sales.internal.service.DemandService;
import com.oakebase.sales.internal.web.view.DemandResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

/**
 * HTTP for the next-day demand view (core plan 30). A read: no key, no version, safe to repeat. Which places appear is the
 * caller's {@code SALES.READ} reach, decided in the service (rule 12), never here.
 */
@RestController
@RequestMapping("/api/v1/sales/demand")
class DemandController {

    private final DemandService demand;

    DemandController(DemandService demand) {
        this.demand = demand;
    }

    /**
     * What is wanted on {@code date} per place and product, against what is on the shelf. {@code locationId} and
     * {@code orgUnitId} (the unit and the places it runs now) only narrow.
     */
    @GetMapping
    DemandResponse demand(@RequestParam UUID organizationId,
                          @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                          @RequestParam(required = false) UUID locationId,
                          @RequestParam(required = false) UUID orgUnitId) {
        return demand.demand(organizationId, date, locationId, orgUnitId);
    }
}
