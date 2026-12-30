package com.bium.domain.recipe.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.bium.domain.fridge.entity.Fridge;
import com.bium.domain.fridge.repository.FridgeRepository;
import com.bium.domain.fridge.service.FridgeAccessValidator;
import com.bium.domain.ingredient.repository.FridgeItemRepository;
import com.bium.domain.recipe.dto.RecipePageResponse;
import com.bium.domain.recipe.dto.RecipeRecommendationResponse;
import com.bium.domain.recipe.dto.RecipeResponse;
import com.bium.domain.recipe.entity.Recipe;
import com.bium.domain.recipe.entity.RecipeIngredient;
import com.bium.domain.recipe.entity.RecipeType;
import com.bium.domain.recipe.recommendation.RecommendationCache;
import com.bium.domain.recipe.recommendation.RecommendationIngredient;
import com.bium.domain.recipe.recommendation.RecommendationRateLimiter;
import com.bium.domain.recipe.recommendation.RecommendedRecipe;
import com.bium.domain.recipe.repository.RecipeIngredientRepository;
import com.bium.domain.recipe.repository.RecipeRepository;
import com.bium.domain.user.entity.User;
import com.bium.domain.user.repository.UserRepository;
import com.bium.global.exception.BusinessException;
import com.bium.global.exception.ErrorCode;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class RecipeService {

	static final int PAGE_SIZE = 12;

	private final RecipeRecommendationService recommendationService;
	private final RecommendationRateLimiter rateLimiter;
	private final RecommendationCache recommendationCache;
	private final FridgeAccessValidator fridgeAccessValidator;
	private final FridgeRepository fridgeRepository;
	private final FridgeItemRepository fridgeItemRepository;
	private final UserRepository userRepository;
	private final RecipeRepository recipeRepository;
	private final RecipeFinder recipeFinder;
	private final RecipeIngredientRepository recipeIngredientRepository;
	private final TransactionTemplate transactionTemplate;
	private final Clock clock;

	/**
	 * 냉장고 재료로 레시피를 추천받아 저장한다.
	 * Claude API 응답을 기다리는 동안 DB 연결을 잡고 있지 않도록 저장할 때만 트랜잭션을 연다.
	 */
	public RecipeRecommendationResponse recommend(Long userId, Long fridgeId, boolean prioritizeUrgent) {
		fridgeAccessValidator.validateMember(fridgeId, userId);
		List<RecommendationIngredient> ingredients = findIngredients(fridgeId);
		// 쓸 재료가 없는 요청은 Claude API를 부르지 않으므로 호출 수를 쓰기 전에 거절한다
		LocalDate today = LocalDate.now(clock);
		if (ingredients.stream().noneMatch(ingredient -> ingredient.isUsable(today))) {
			throw new BusinessException(ErrorCode.NO_USABLE_INGREDIENT);
		}
		// 재료가 그대로면 Claude API를 부르지 않고 저장해 둔 추천을 바로 돌려준다. 호출 수도 쓰지 않는다
		String cacheKey = RecommendationCache.keyOf(fridgeId, prioritizeUrgent, ingredients, today);
		Optional<RecipeRecommendationResponse> cached = recommendationCache.find(cacheKey)
			.flatMap(recipeIds -> transactionTemplate.execute(status -> findCached(fridgeId, recipeIds)));
		if (cached.isPresent()) {
			return cached.get();
		}
		recommendationCache.evict(cacheKey);
		rateLimiter.check(String.valueOf(userId));

		List<RecommendedRecipe> recommendedRecipes = recommendationService.recommend(ingredients, prioritizeUrgent);

		RecipeRecommendationResponse response = transactionTemplate.execute(status -> new RecipeRecommendationResponse(
			recommendedRecipes.stream()
				.map(recipe -> save(userId, fridgeId, recipe, RecipeType.RECOMMEND))
				.toList()));
		recommendationCache.put(cacheKey, response.recipes().stream().map(RecipeResponse::id).toList());
		return response;
	}

	// 기억해 둔 레시피를 다시 읽는다. 하나라도 지웠거나 다른 냉장고 것이면 쓰지 않고 새로 추천받는다
	private Optional<RecipeRecommendationResponse> findCached(Long fridgeId, List<Long> recipeIds) {
		Map<Long, Recipe> recipes = recipeRepository.findAllById(recipeIds).stream()
			.collect(Collectors.toMap(Recipe::getId, recipe -> recipe));
		boolean usable = recipeIds.stream()
			.map(recipes::get)
			.allMatch(recipe -> recipe != null && !recipe.isDeleted() && recipe.getFridge().getId().equals(fridgeId));
		if (!usable) {
			return Optional.empty();
		}
		Map<Long, List<RecipeIngredient>> ingredients = recipeIngredientRepository.findAllByRecipeIdInOrderByIdAsc(
				recipeIds).stream()
			.collect(Collectors.groupingBy(ingredient -> ingredient.getRecipe().getId()));
		return Optional.of(new RecipeRecommendationResponse(recipeIds.stream()
			.map(id -> RecipeResponse.of(recipes.get(id), ingredients.getOrDefault(id, List.of())))
			.toList()));
	}

	/**
	 * 만들고 싶은 음식의 레시피를 받아 저장한다. 냉장고에 없는 재료는 MISSING으로 저장하고, 장보기 목록에는 담지 않는다.
	 * 냉장고가 비어 있어도 만들 수 있다.
	 */
	public RecipeResponse recommendTarget(Long userId, Long fridgeId, String dishName) {
		fridgeAccessValidator.validateMember(fridgeId, userId);
		List<RecommendationIngredient> ingredients = findIngredients(fridgeId);
		rateLimiter.check(String.valueOf(userId));

		RecommendedRecipe recommendedRecipe = recommendationService.recommendTarget(dishName, ingredients);

		return transactionTemplate.execute(status -> save(userId, fridgeId, recommendedRecipe, RecipeType.TARGET));
	}

	@Transactional(readOnly = true)
	public RecipeResponse getRecipe(Long userId, Long recipeId) {
		Recipe recipe = recipeFinder.findAccessible(userId, recipeId);
		return RecipeResponse.of(recipe, recipeIngredientRepository.findAllByRecipeIdInOrderByIdAsc(List.of(recipeId)));
	}

	// 추천받은 레시피와 만들고 싶은 음식 레시피를 함께 최신순으로 준다
	@Transactional(readOnly = true)
	public RecipePageResponse getRecipes(Long userId, Long fridgeId, Long cursor) {
		fridgeAccessValidator.validateMember(fridgeId, userId);
		long before = cursor == null ? Long.MAX_VALUE : cursor;
		// 한 개를 더 읽어 다음 페이지가 있는지 본다
		List<Recipe> recipes = recipeRepository.findPageByFridgeIdBefore(fridgeId, before,
			PageRequest.of(0, PAGE_SIZE + 1));

		boolean hasNext = recipes.size() > PAGE_SIZE;
		List<Recipe> shown = hasNext ? recipes.subList(0, PAGE_SIZE) : recipes;
		// 레시피마다 재료를 따로 읽지 않게 한 번에 읽어 나눈다
		Map<Long, List<RecipeIngredient>> ingredients = recipeIngredientRepository.findAllByRecipeIdInOrderByIdAsc(
				shown.stream().map(Recipe::getId).toList()).stream()
			.collect(Collectors.groupingBy(ingredient -> ingredient.getRecipe().getId()));
		List<RecipeResponse> responses = shown.stream()
			.map(recipe -> RecipeResponse.of(recipe, ingredients.getOrDefault(recipe.getId(), List.of())))
			.toList();
		Long nextCursor = hasNext ? shown.get(shown.size() - 1).getId() : null;
		return new RecipePageResponse(responses, nextCursor);
	}

	// 냉장고 멤버면 누구나 지울 수 있다. 요리 기록·장보기 목록에 남은 레시피 이름은 그대로 보인다
	@Transactional
	public void delete(Long userId, Long recipeId) {
		recipeFinder.findAccessible(userId, recipeId).delete(LocalDateTime.now(clock));
	}

	private List<RecommendationIngredient> findIngredients(Long fridgeId) {
		return fridgeItemRepository.findAllByFridgeIdAndDeletedAtIsNull(fridgeId).stream()
			.map(item -> new RecommendationIngredient(item.getId(), item.getName(), item.getEmoji(),
				item.getExpiresAt()))
			.toList();
	}

	private RecipeResponse save(Long userId, Long fridgeId, RecommendedRecipe recommendedRecipe, RecipeType type) {
		Recipe recipe = recipeRepository.save(toRecipe(recommendedRecipe, fridgeRepository.getReferenceById(fridgeId),
			userRepository.getReferenceById(userId), type));
		List<RecipeIngredient> ingredients = recipeIngredientRepository.saveAll(
			recommendedRecipe.ingredients().stream()
				.map(ingredient -> RecipeIngredient.builder()
					.recipe(recipe)
					.name(ingredient.name())
					.amount(ingredient.amount())
					.source(ingredient.source())
					.isRequired(ingredient.required())
					.build())
				.toList());
		return RecipeResponse.of(recipe, ingredients);
	}

	private Recipe toRecipe(RecommendedRecipe recommendedRecipe, Fridge fridge, User user, RecipeType type) {
		return Recipe.builder()
			.fridge(fridge)
			.requestedBy(user)
			.type(type)
			.title(recommendedRecipe.name())
			.emoji(recommendedRecipe.emoji())
			.summary(recommendedRecipe.summary())
			.steps(recommendedRecipe.steps())
			.tips(recommendedRecipe.tips())
			.cookMinutes(recommendedRecipe.cookTimeMinutes())
			.difficulty(recommendedRecipe.difficulty())
			.servings(recommendedRecipe.servings())
			.caloriesKcal(recommendedRecipe.caloriesKcal())
			.proteinG(recommendedRecipe.nutrition().proteinG())
			.carbohydrateG(recommendedRecipe.nutrition().carbohydrateG())
			.fatG(recommendedRecipe.nutrition().fatG())
			.build();
	}

}
