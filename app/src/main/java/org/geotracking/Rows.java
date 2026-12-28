package org.geotracking;

import android.location.GnssClock;
import android.location.GnssMeasurement;
import android.location.GnssMeasurementsEvent;
import android.location.Location;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class Rows {
    private final long sessionStartElapsedRealtimeNanos;

    Rows(long sessionStartElapsedRealtimeNanos) {
        this.sessionStartElapsedRealtimeNanos = sessionStartElapsedRealtimeNanos;
    }

    private JSONObject stamp(long event, long received, String source) throws JSONException {
        return new JSONObject().put("elapsedRealtimeNanos", event)
                .put("callbackElapsedRealtimeNanos", received)
                .put("sessionOffsetNanos", received - sessionStartElapsedRealtimeNanos)
                .put("timeSource", source);
    }

    JSONObject location(Location fix, long received) throws JSONException {
        JSONObject row = stamp(fix.getElapsedRealtimeNanos(), received, "location")
                .put("provider", fix.getProvider()).put("utcMillis", fix.getTime())
                .put("latitude", fix.getLatitude()).put("longitude", fix.getLongitude())
                .put("mock", fix.isMock());
        if (fix.hasElapsedRealtimeUncertaintyNanos())
            row.put("elapsedUncertaintyNanos", fix.getElapsedRealtimeUncertaintyNanos());
        if (fix.hasAltitude()) row.put("altitudeMeters", fix.getAltitude());
        if (fix.hasAccuracy()) row.put("accuracyMeters", fix.getAccuracy());
        if (fix.hasVerticalAccuracy()) row.put("verticalAccuracyMeters", fix.getVerticalAccuracyMeters());
        if (fix.hasBearing()) row.put("bearingDegrees", fix.getBearing());
        if (fix.hasBearingAccuracy()) row.put("bearingAccuracyDegrees", fix.getBearingAccuracyDegrees());
        if (fix.hasSpeed()) row.put("speedMps", fix.getSpeed());
        if (fix.hasSpeedAccuracy()) row.put("speedAccuracyMps", fix.getSpeedAccuracyMetersPerSecond());
        return row;
    }

    JSONObject gnss(GnssMeasurementsEvent event, long received) throws JSONException {
        GnssClock c = event.getClock();
        boolean timed = c.hasElapsedRealtimeNanos();
        JSONObject row = stamp(timed ? c.getElapsedRealtimeNanos() : received, received,
                timed ? "gnssClock" : "callback");
        if (c.hasElapsedRealtimeUncertaintyNanos())
            row.put("elapsedUncertaintyNanos", c.getElapsedRealtimeUncertaintyNanos());
        JSONObject clock = new JSONObject().put("timeNanos", c.getTimeNanos())
                .put("hardwareClockDiscontinuityCount", c.getHardwareClockDiscontinuityCount());
        if (c.hasLeapSecond()) clock.put("leapSecond", c.getLeapSecond());
        if (c.hasFullBiasNanos()) clock.put("fullBiasNanos", c.getFullBiasNanos());
        if (c.hasBiasNanos()) clock.put("biasNanos", c.getBiasNanos());
        if (c.hasBiasUncertaintyNanos()) clock.put("biasUncertaintyNanos", c.getBiasUncertaintyNanos());
        if (c.hasTimeUncertaintyNanos()) clock.put("timeUncertaintyNanos", c.getTimeUncertaintyNanos());
        if (c.hasDriftNanosPerSecond()) clock.put("driftNanosPerSecond", c.getDriftNanosPerSecond());
        if (c.hasDriftUncertaintyNanosPerSecond())
            clock.put("driftUncertaintyNanosPerSecond", c.getDriftUncertaintyNanosPerSecond());
        JSONArray signals = new JSONArray();
        for (GnssMeasurement m : event.getMeasurements()) {
            JSONObject signal = new JSONObject().put("svid", m.getSvid())
                    .put("constellationType", m.getConstellationType())
                    .put("state", m.getState()).put("timeOffsetNanos", m.getTimeOffsetNanos())
                    .put("receivedSvTimeNanos", m.getReceivedSvTimeNanos())
                    .put("receivedSvTimeUncertaintyNanos", m.getReceivedSvTimeUncertaintyNanos())
                    .put("cn0DbHz", m.getCn0DbHz())
                    .put("pseudorangeRateMps", m.getPseudorangeRateMetersPerSecond())
                    .put("pseudorangeRateUncertaintyMps", m.getPseudorangeRateUncertaintyMetersPerSecond())
                    .put("adrState", m.getAccumulatedDeltaRangeState())
                    .put("adrMeters", m.getAccumulatedDeltaRangeMeters())
                    .put("adrUncertaintyMeters", m.getAccumulatedDeltaRangeUncertaintyMeters())
                    .put("multipathIndicator", m.getMultipathIndicator());
            if (m.hasCarrierFrequencyHz()) signal.put("carrierFrequencyHz", m.getCarrierFrequencyHz());
            if (m.hasCodeType()) signal.put("codeType", m.getCodeType());
            if (m.hasBasebandCn0DbHz()) signal.put("basebandCn0DbHz", m.getBasebandCn0DbHz());
            signals.put(signal);
        }
        return row.put("clock", clock).put("measurements", signals);
    }
}
