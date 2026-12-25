package com.apache.navbridge.manual;

/**
 * Single fuel-up log entry for tracking real-world mileage (km/L) using live ODO.
 */
public final class FuelLogEntry {
    public final String id;
    public final String date;
    public final double odoKm;
    public final double liters;
    public final double costInr;
    public double mileageKmpl;

    public FuelLogEntry(String id, String date, double odoKm, double liters, double costInr, double mileageKmpl) {
        this.id = id != null ? id : "";
        this.date = date != null ? date : "";
        this.odoKm = odoKm;
        this.liters = liters;
        this.costInr = costInr;
        this.mileageKmpl = mileageKmpl;
    }
}
