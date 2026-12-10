package dev.eryos.saoautofarm.map;

import dev.eryos.saoautofarm.detect.TrackedEntity;
import dev.eryos.saoautofarm.zones.Zone;

import java.util.Collection;
import java.util.List;

/** Puente hacia el mod de mapa (JourneyMap). Sin JourneyMap no hace nada. */
public interface MapBridge {
	void updateZones(String dimension, List<Zone> zones);

	void updateLive(String dimension, Collection<TrackedEntity> live);

	MapBridge NONE = new MapBridge() {
		@Override
		public void updateZones(String dimension, List<Zone> zones) {
		}

		@Override
		public void updateLive(String dimension, Collection<TrackedEntity> live) {
		}
	};
}
