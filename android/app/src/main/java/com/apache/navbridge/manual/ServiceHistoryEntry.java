package com.apache.navbridge.manual;

/**
 * Immutable record representing a single motorcycle service or maintenance log entry.
 */
public final class ServiceHistoryEntry {
    public final String id;
    public final String date;
    public final int odoKm;
    public final String serviceType;
    public final String workDone;
    public final int costInr;
    public final String serviceCenter;
    public final String notes;

    public ServiceHistoryEntry(
            String id,
            String date,
            int odoKm,
            String serviceType,
            String workDone,
            int costInr,
            String serviceCenter,
            String notes
    ) {
        this.id = id != null ? id : "";
        this.date = date != null ? date : "";
        this.odoKm = Math.max(0, odoKm);
        this.serviceType = serviceType != null ? serviceType : "";
        this.workDone = workDone != null ? workDone : "";
        this.costInr = Math.max(0, costInr);
        this.serviceCenter = serviceCenter != null ? serviceCenter : "";
        this.notes = notes != null ? notes : "";
    }
}
