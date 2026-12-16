package github.paroj.dsub2000.service.parser;

import androidx.test.platform.app.InstrumentationRegistry;

import junit.framework.TestCase;

import java.io.StringReader;

import github.paroj.dsub2000.domain.PlayerQueue;

/** Pins how the server's play queue timestamp is interpreted. */
public class PlayQueueParserTest extends TestCase {

	public void testTimestampFormats() throws Exception {
		String[] timestamps = {
				"2026-11-06T12:00:00",
				"2026-11-06T12:00:00Z",
				// 12:00+02:00 is 10:00 UTC. Ignoring the offset would shift the queue two hours into the future.
				"2026-11-06T12:00:00+02:00",
				"2026-11-06T12:00:00.123456789Z"
		};
		long[] expected = {
				1793966400000L,
				1793966400000L,
				1793959200000L,
				1793966400123L
		};

		for (int i = 0; i < timestamps.length; i++) {
			PlayerQueue queue = parse(timestamps[i]);
			assertEquals(timestamps[i], expected[i], queue.changed.getTime());
		}
	}

	public void testInvalidTimestampDoesNotFailTheQueue() throws Exception {
		PlayerQueue queue = parse("not a date");
		assertNull(queue.changed);
		assertEquals(1, queue.songs.size());
	}

	private PlayerQueue parse(String changed) throws Exception {
		String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
				"<subsonic-response xmlns=\"http://subsonic.org/restapi\" status=\"ok\" version=\"1.16.1\">" +
				"<playQueue current=\"1\" position=\"42\" changed=\"" + changed + "\">" +
				"<entry id=\"1\" title=\"Song\" isDir=\"false\" suffix=\"mp3\"/>" +
				"</playQueue></subsonic-response>";
		PlayQueueParser parser = new PlayQueueParser(InstrumentationRegistry.getInstrumentation().getTargetContext(), 0);
		return parser.parse(new StringReader(xml), null);
	}
}
