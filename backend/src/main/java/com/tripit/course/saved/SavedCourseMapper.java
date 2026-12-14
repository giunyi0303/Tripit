package com.tripit.course.saved;

import com.tripit.course.dto.CourseItemDto;
import com.tripit.course.dto.FillerDto;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface SavedCourseMapper {

    void insertCourse(SavedCourse course);

    void insertItems(@Param("courseId") long courseId, @Param("items") List<CourseItemDto> items);

    void insertFillers(@Param("courseId") long courseId, @Param("fillers") List<FillerDto> fillers);

    /** 최근에 저장한 순. */
    List<SavedCourse> findByMemberId(@Param("memberId") long memberId, @Param("onSale") String onSale,
                                     @Param("now") LocalDateTime now);

    SavedCourse findByIdAndMemberId(@Param("id") long id, @Param("memberId") long memberId);

    List<SavedCourseItem> findItems(@Param("courseId") long courseId, @Param("onSale") String onSale,
                                    @Param("now") LocalDateTime now);

    List<SavedCourseDetail.Filler> findFillers(@Param("courseId") long courseId);

    /** 일정(course_items, course_fillers)은 외래 키의 ON DELETE CASCADE로 함께 지워진다. */
    int deleteByIdAndMemberId(@Param("id") long id, @Param("memberId") long memberId);
}
