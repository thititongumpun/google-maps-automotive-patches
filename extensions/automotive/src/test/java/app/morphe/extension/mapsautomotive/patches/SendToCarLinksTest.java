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

    /** Google writes the ftid words without leading zeros, so about one place in 16 has a shorter second word. */
    @Test public void aShorterPlaceNumberIsStillThatPlace() {
        String exact = "https://www.google.com/maps/dir/?api=1&destination=Cafe&destination_place_id=ChIJF_Nfdl6b4jAR9D13vwX5KQ0&travelmode=driving";
        String link = "https://maps.google.com/?q=Cafe&ftid=0x30e29b5e765ff317:0x";
        assertEquals(exact, SendToCarLinks.tripUrl(link + "d29f905bf773df4&entry=gps", "NOTIFICATION_TAP"));
        assertEquals(exact, SendToCarLinks.tripUrl(link + "0d29f905bf773df4&entry=gps", "NOTIFICATION_TAP"));
        assertEquals(link + "0", SendToCarLinks.tripUrl(link + "0", "NOTIFICATION_TAP"));
    }

    @Test public void languageAndRegionDoNotStopTheConversion() {
        assertEquals("https://www.google.com/maps/dir/?api=1&destination=14.5,101.4&travelmode=driving",
                SendToCarLinks.tripUrl("https://maps.google.com/?q=14.5,101.4&hl=th&gl=th&coh=1&entry=gps", "NOTIFICATION_TAP"));
    }

    @Test public void theLogNamesTheOutcomeAndNeverThePlace() {
        assertEquals("C5 sent trip: exact point", log(PIN));
        assertEquals("C5 sent trip: exact place", log(PLACE));
        assertEquals("C5 sent trip: left to Maps, params q,ftid,entry,shh,g_st,waypoints", log(PLACE + "&waypoints=15,102"));
        assertEquals("C5 sent trip: left to Maps, params ?", log("https://www.google.com/maps/place/Home/data=1?14.5,101.4"));
        assertEquals("C5 sent trip: left to Maps, params none", log("https://www.google.com/maps/place/Home/@14.5,101.4"));
    }

    private static String log(String url) {
        return SendToCarLinks.tripLog(url, SendToCarLinks.tripUrl(url, "NOTIFICATION_TAP"));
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
