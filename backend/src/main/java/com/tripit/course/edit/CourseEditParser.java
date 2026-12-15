package com.tripit.course.edit;

import com.tripit.ai.parse.RuleConditionParser;
import com.tripit.condition.PreferenceTagRegistry;
import com.tripit.condition.ProductType;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * "2번 코스에서 숙소만 더 싼 걸로" 같은 문장을 규칙으로 읽는다. LLM은 부르지 않는다.
 * 읽는 것은 코스 번호, 바꿀 매물 유형, 더 싸게, 취향·활동 태그, 할 일(바꾸기, 빼기, 더하기, 가깝게, 스타일 바꾸기),
 * 마음에 든다고 한 매물 유형이다.
 */
@Component
public class CourseEditParser {

    private static final Pattern RANK = Pattern.compile("(?:([1-3])|(첫|두|세))\\s*(?:번\\s*째|번)\\s*(?:코스|추천)");
    private static final Map<String, Integer> ORDINALS = Map.of("첫", 1, "두", 2, "세", 3);
    private static final Pattern STAY = Pattern.compile("숙소|숙박|호텔|펜션|리조트|게스트하우스|잠자리|자는\\s*곳");
    private static final Pattern EXPERIENCE = Pattern.compile("체험|액티비티|클래스|투어");
    private static final Pattern TICKET = Pattern.compile("이용권|입장권|티켓|관람");
    private static final Pattern CHEAPER = Pattern.compile("싼|싸게|저렴|덜\\s*비싼|가격\\s*(?:을|이)?\\s*(?:낮|내려|줄)|아끼|절약");
    private static final String TYPE_WORDS = "숙소|숙박|호텔|펜션|리조트|게스트하우스|체험|액티비티|클래스|투어|이용권|입장권|티켓";
    /** "숙소는 마음에 드는데", "호텔은 그대로 두고" */
    private static final Pattern LOCKED = Pattern.compile("(" + TYPE_WORDS + ")\\s*(?:은|는|이|가|도)?\\s*"
            + "(?:마음에\\s*드|맘에\\s*드|마음에\\s*들|맘에\\s*들|좋(?:은데|아|고|으니)|괜찮|그대로|유지|두고|놔두|남겨)");
    /** 다른 매물로 바꾸라는 말. 있으면 빼기가 아니라 바꾸기다 */
    private static final Pattern SWAP = Pattern.compile("다른|대신|바꿔|바꾸|바꿀|(?:으로|로)\\s*(?:해|줘|가|하자)");
    private static final Pattern REMOVE = Pattern.compile("빼\\s*(?:줘|주세요|주라|자|요|기|버려|도\\s*돼)|빼$|없애|지워|제외해|안\\s*갈래|취소해");
    private static final Pattern ADD = Pattern.compile("하나\\s*더|한\\s*(?:개|곳|군데)\\s*더|더\\s*(?:넣|추가|할|하고)|추가|남은\\s*(?:예산|돈|시간)");
    private static final Pattern CLOSER = Pattern.compile("이동\\s*(?:시간|거리)?\\s*(?:을|이|좀)?\\s*(?:줄|짧|적게|덜)|동선|가까운|가깝게|덜\\s*움직|멀어");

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
        // 마음에 든다고 한 유형은 고칠 대상에서 빼고, 그 말은 대상 유형을 찾을 때 지운다
        List<ProductType> locked = new ArrayList<>();
        Matcher lock = LOCKED.matcher(text);
        StringBuilder rest = new StringBuilder();
        while (lock.find()) {
            ProductType type = typeOf(lock.group(1));
            if (type != null && !locked.contains(type)) {
                locked.add(type);
            }
            lock.appendReplacement(rest, " ");
        }
        lock.appendTail(rest);
        String about = rest.toString();
        ProductType target = typeOf(about);

        // 취향 태그는 활동 이름과 "예산"을 지운 말에서 읽는다 ("서핑"이 바다로, "예산"의 산이 산으로 읽히지 않게)
        String themeText = about.replace("예산", " ");
        for (String word : preferenceTags.activityWords()) {
            themeText = themeText.replace(word, " ");
        }
        PreferenceTagRegistry.Split tastes = preferenceTags.split(themeText);
        PreferenceTagRegistry.Activities activities = preferenceTags.readActivities(about);
        Set<String> wanted = new LinkedHashSet<>(tastes.liked());
        Set<String> unwanted = new LinkedHashSet<>(tastes.disliked());
        unwanted.addAll(activities.disliked());

        boolean swap = SWAP.matcher(about).find();
        CourseEdit.Action action = CourseEdit.Action.REPLACE;
        String style = RuleConditionParser.parseTravelStyle(about);
        boolean cheaper = CHEAPER.matcher(about).find();
        if (REMOVE.matcher(about).find() && !swap) {
            action = CourseEdit.Action.REMOVE;
            // "서핑 빼줘": 말한 활동·취향이 뺄 매물이다
            unwanted.addAll(activities.liked());
            unwanted.addAll(activities.required());
            unwanted.addAll(wanted);
            wanted.clear();
        } else if (ADD.matcher(about).find() && !swap) {
            action = CourseEdit.Action.ADD;
            wanted.addAll(activities.liked());
            wanted.addAll(activities.required());
        } else if (CLOSER.matcher(about).find()) {
            action = CourseEdit.Action.CLOSER;
        } else if (style != null && target == null && !cheaper && wanted.isEmpty() && unwanted.isEmpty()) {
            action = CourseEdit.Action.STYLE;
        } else {
            // "요트로 바꿔줘": 말한 활동은 새 매물에 있어야 한다
            wanted.addAll(activities.liked());
        }
        return new CourseEdit(rankNo, target, cheaper, List.copyOf(wanted), List.copyOf(unwanted), action, List.copyOf(locked),
                action == CourseEdit.Action.STYLE ? style : null);
    }

    private static ProductType typeOf(String text) {
        return STAY.matcher(text).find() ? ProductType.STAY
                : EXPERIENCE.matcher(text).find() ? ProductType.EXPERIENCE
                : TICKET.matcher(text).find() ? ProductType.TICKET : null;
    }
}
