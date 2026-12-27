package app.morphe.extension.mapsautomotive.patches;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class SendToCarLinksTest {
    private static final String PIN = "https://maps.google.com?q=13.1234560,100.7654321&entry=gps&shh=CAE&lucs=,123&g_ep=abc%3D&skid=test&g_st=ic";
    private static final String PLACE = "https://maps.google.com/?q=Test+Cafe+%E0%B8%81+82+Village,+District"
            + "&ftid=0x3123456789abcdef:0xfedcba9876543210&entry=gps&shh=CAE&g_st=ic";

    @Test public void sentPinPreviewsDirectionsToTheExactCoordinates() {
        assertEquals("https://www.google.com/maps/dir/?api=1&destination=13.1234560,100.7654321&travelmode=driving",
                SendToCarLinks.tripUrl(PIN, "NOTIFICATION_TAP"));
        assertEquals("https://www.google.com/maps/dir/?api=1&destination=-33.1,151.2&travelmode=driving",
                SendToCarLinks.tripUrl("https://maps.google.com/?q=-33.1%2C151.2", "FIRST_SHOW_AFTER_RESTART"));
    }

    @Test public void namedPlaceUsesItsIdInsteadOfSearchingTheWholeAddress() {
        assertEquals("https://www.google.com/maps/dir/?api=1&destination=Test+Cafe+%E0%B8%81+82+Village,+District"
                        + "&destination_place_id=ChIJ782riWdFIzEREDJUdpi63P4&travelmode=driving",
                SendToCarLinks.tripUrl(PLACE, "FIRST_SHOW_ACTIVITY_IN_FOREGROUND"));
    }

    @Test public void ordinaryLinksStaySearches() {
        assertEquals(PLACE, SendToCarLinks.tripUrl(PLACE, null));
        assertEquals(PIN, SendToCarLinks.tripUrl(PIN, null));
        assertEquals(PIN, SendToCarLinks.tripUrl(PIN, "NONE"));
    }

    @Test public void placeDetailsRoutesAndInvalidPointsPassThrough() {
        for (String url : new String[]{
                "https://maps.google.com?q=Test+Cafe",
                PLACE + "&waypoints=15,102",
                PLACE.replace("0xfedcba9876543210", "invalid"),
                "https://maps.google.com?q=14.5,101.4&ftid=0x123:0x456",
                "https://www.google.com/maps/dir/?api=1&destination=14,101&waypoints=15,100",
                "https://maps.google.com?q=14.5,101.4&daddr=15,102",
                "https://maps.google.com?q=91,100",
                "https://maps.google.com?q=-10,-181"}) {
            assertEquals(url, SendToCarLinks.tripUrl(url, "RESHOW"));
        }
    }
}
