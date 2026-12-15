package com.tripit.course.edit;

import com.tripit.ai.parse.RuleConditionParser;
import com.tripit.condition.PreferenceTagRegistry;
import com.tripit.condition.ProductType;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * "2번 코스에서 숙소만 더 싼 걸로" 같은 문장을 규칙으로 읽는다. LLM은 부르지 않는다.
 * 읽는 것은 코스 번호, 바꿀 매물 유형, 더 싸게, 취향 태그뿐이다.
 */
@Component
public class CourseEditParser {

    private static final Pattern RANK = Pattern.compile("(?:([1-3])|(첫|두|세))\\s*(?:번\\s*째|번)\\s*(?:코스|추천)");
    private static final Map<String, Integer> ORDINALS = Map.of("첫", 1, "두", 2, "세", 3);
    private static final Pattern STAY = Pattern.compile("숙소|숙박|호텔|펜션|리조트|게스트하우스|잠자리|자는\\s*곳");
    private static final Pattern EXPERIENCE = Pattern.compile("체험|액티비티|클래스|투어");
    private static final Pattern TICKET = Pattern.compile("이용권|입장권|티켓|관람");
    private static final Pattern CHEAPER = Pattern.compile("싼|싸게|저렴|덜\\s*비싼|가격\\s*(?:을|이)?\\s*(?:낮|내려|줄)|아끼|절약");

    private final PreferenceTagRegistry preferenceTags;

    public CourseEditParser(PreferenceTagRegistry preferenceTags) {
        this.preferenceTags = preferenceTags;
    }

    public CourseEdit parse(String sentence) {
        String text = RuleConditionParser.normalize(sentence);
        Matcher rank = RANK.matcher(text);
        Integer rankNo = null;
        if (rank.find()) {
            rankNo = rank.group(1) != null ? Integer.parseInt(rank.group(1)) : ORDINALS.get(rank.group(2));
        }
        ProductType target = STAY.matcher(text).find() ? ProductType.STAY
                : EXPERIENCE.matcher(text).find() ? ProductType.EXPERIENCE
                : TICKET.matcher(text).find() ? ProductType.TICKET : null;
        PreferenceTagRegistry.Split tastes = preferenceTags.split(text);
        return new CourseEdit(rankNo, target, CHEAPER.matcher(text).find(), tastes.liked(), tastes.disliked());
    }
}
