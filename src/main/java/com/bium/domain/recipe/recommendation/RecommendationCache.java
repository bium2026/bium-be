package com.bium.domain.recipe.recommendation;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

/**
 * 냉장고 재료가 그대로인 채로 다시 추천받으면 Claude API를 부르지 않고 앞서 저장한 레시피를 돌려주려고 기억한다.
 * 추천 한 번에 수십 초가 걸려서, 재료가 바뀌지 않은 같은 날의 요청은 저장된 결과로 바로 응답한다.
 * 키에 날짜를 넣어 남은 날 수가 바뀌는 다음 날에는 새로 추천받고, 서버를 다시 켜면 비워진다.
 */
@Component
public class RecommendationCache {

	// 냉장고 하나에 키가 하루 몇 개 생기는 정도라 오래된 것부터 지워 메모리를 묶어 둔다
	private static final int MAX_ENTRIES = 1000;

	private final Map<String, List<Long>> recipeIdsByKey = new LinkedHashMap<>(16, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, List<Long>> eldest) {
			return size() > MAX_ENTRIES;
		}
	};

	public synchronized Optional<List<Long>> find(String key) {
		return Optional.ofNullable(recipeIdsByKey.get(key));
	}

	public synchronized void put(String key, List<Long> recipeIds) {
		recipeIdsByKey.put(key, List.copyOf(recipeIds));
	}

	public synchronized void evict(String key) {
		recipeIdsByKey.remove(key);
	}

	// 재료 이름·유통기한과 옵션이 같으면 같은 키다. 재료 순서나 id가 달라도 내용이 같으면 같은 추천으로 본다
	public static String keyOf(Long fridgeId, boolean prioritizeUrgent, List<RecommendationIngredient> ingredients,
		LocalDate today) {
		String contents = ingredients.stream()
			.filter(ingredient -> ingredient.isUsable(today))
			.sorted(Comparator.comparing(RecommendationIngredient::name)
				.thenComparing(ingredient -> String.valueOf(ingredient.expiryDate())))
			.map(ingredient -> ingredient.name() + "|" + ingredient.expiryDate())
			.collect(Collectors.joining(","));
		return fridgeId + ":" + prioritizeUrgent + ":" + today + ":" + contents;
	}

}
