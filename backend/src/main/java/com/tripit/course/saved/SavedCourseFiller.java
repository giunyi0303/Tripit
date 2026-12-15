package com.tripit.course.saved;

/** course_fillers 한 행. */
public record SavedCourseFiller(String contentId, String contentType, String title, Double lat, Double lng, int dayNo, int seq) {
}
