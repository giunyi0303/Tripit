package com.tripit.external.place;

/**
 * TourAPI 장소 하나.
 */
public record Place(String contentId, PlaceType type, String title, double lat, double lng,
                    String address, String imageUrl) {
}
