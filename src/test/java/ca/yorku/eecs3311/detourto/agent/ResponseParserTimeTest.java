package ca.yorku.eecs3311.detourto.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;

import ca.yorku.eecs3311.detourto.domain.TransitNetwork;
import ca.yorku.eecs3311.detourto.domain.TripQuery;
import ca.yorku.eecs3311.detourto.infrastructure.GtfsStaticLoader;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** A clock time that has already passed today means that time tomorrow, never "now". */
class ResponseParserTimeTest {

    static TransitNetwork net;
    final ResponseParser parser = new ResponseParser();

    @BeforeAll
    static void load() throws IOException {
        net = new GtfsStaticLoader().load(Path.of("data/sample/mini-gtfs"));
    }

    TripQuery parse(String time, LocalDateTime now) {
        return (TripQuery) parser.toTripRequest("{\"type\":\"trip\",\"origin_stop_id\":\"STN_KE\","
                + "\"destination_stop_id\":\"STN_UN\",\"time\":\"" + time + "\",\"time_type\":\"depart_at\"}", net, now);
    }

    @Test
    void pastTimeTodayRollsToTomorrow() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 14, 11, 36);
        assertEquals(LocalDateTime.of(2026, 12, 15, 8, 0), parse("2026-12-14T08:00", now).time());
    }

    @Test
    void laterTodayAndExplicitFutureDatesAreKept() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 14, 11, 36);
        assertEquals(LocalDateTime.of(2026, 12, 14, 18, 0), parse("2026-12-14T18:00", now).time());
        assertEquals(LocalDateTime.of(2026, 12, 16, 8, 0), parse("2026-12-16T08:00", now).time());
        assertEquals(LocalDateTime.of(2026, 12, 14, 11, 33), parse("2026-12-14T11:33", now).time(),
                "a few minutes ago still counts as now");
    }
}
