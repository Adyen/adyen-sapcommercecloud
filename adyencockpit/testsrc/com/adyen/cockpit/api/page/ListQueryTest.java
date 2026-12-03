package com.adyen.cockpit.api.page;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Test;

import com.adyen.cockpit.api.CockpitApiException;
import com.adyen.cockpit.api.CockpitRequest;
import com.adyen.cockpit.api.ErrorCode;

import de.hybris.bootstrap.annotations.UnitTest;
import jakarta.servlet.http.HttpServletRequest;

@UnitTest
public class ListQueryTest
{
	private static final Set<String> SORTABLE = Set.of("name", "created");
	private static final Set<String> FILTERS = Set.of("status", "store");

	/** Parameters in the given order; a value list may repeat the parameter. */
	private static CockpitRequest request(final Object... nameValues)
	{
		final Map<String, String[]> map = new LinkedHashMap<>();
		for (int i = 0; i < nameValues.length; i += 2)
		{
			map.put((String) nameValues[i], ((List<?>) nameValues[i + 1]).toArray(new String[0]));
		}
		final HttpServletRequest http = mock(HttpServletRequest.class);
		when(http.getParameterMap()).thenReturn(map);
		when(http.getParameter(anyString())).thenAnswer(i ->
		{
			final String[] v = map.get(i.<String> getArgument(0));
			return v == null || v.length == 0 ? null : v[0];
		});
		when(http.getParameterValues(anyString())).thenAnswer(i -> map.get(i.<String> getArgument(0)));
		return new CockpitRequest(http, Map.of(), "cid");
	}

	private static ListQuery parse(final Object... nameValues)
	{
		return ListQuery.from(request(nameValues), SORTABLE, FILTERS);
	}

	@Test
	public void reservedNameInFilterFieldsIsAProgrammingError()
	{
		for (final String reserved : List.of("pageNumber", "pageSize", "next", "sort"))
		{
			assertThrows(IllegalArgumentException.class,
					() -> ListQuery.from(request(), SORTABLE, Set.of("status", reserved)));
			assertThrows(IllegalArgumentException.class,
					() -> ListQuery.from(request(), Set.of("name", reserved), FILTERS));
		}
	}

	@Test
	public void nullFieldSetsAndNullRecordComponentsAreRefused()
	{
		assertThrows(NullPointerException.class, () -> ListQuery.from(request(), null, FILTERS));
		assertThrows(NullPointerException.class, () -> ListQuery.from(request(), SORTABLE, null));
		final PageRequest page = PageRequest.from(request());
		assertThrows(NullPointerException.class, () -> new ListQuery(page, null, Map.of()));
		assertThrows(NullPointerException.class, () -> new ListQuery(page, List.of(), null));
		final Map<String, List<String>> nullValue = new LinkedHashMap<>();
		nullValue.put("status", null);
		assertThrows(NullPointerException.class, () -> new ListQuery(page, List.of(), nullValue));
	}

	private static CockpitApiException refused(final String submitted, final Object... nameValues)
	{
		final CockpitApiException e = assertThrows(CockpitApiException.class, () -> parse(nameValues));
		assertEquals(ErrorCode.INVALID_REQUEST, e.code());
		assertTrue(submitted.isEmpty() || !e.getMessage().contains(submitted));
		return e;
	}

	@Test
	public void noParametersGiveDefaults()
	{
		final ListQuery q = parse();
		assertEquals(1, q.page().pageNumber());
		assertEquals(20, q.page().pageSize());
		assertTrue(q.sort().isEmpty());
		assertTrue(q.filters().isEmpty());
	}

	@Test
	public void singleAndSecondarySortKeepOrder()
	{
		final ListQuery q = parse("sort", List.of("name,asc", "created,desc"));
		assertEquals(List.of(new Sort("name", Sort.Direction.ASC), new Sort("created", Sort.Direction.DESC)), q.sort());
	}

	@Test
	public void badDirectionsAreRefused()
	{
		for (final String bad : List.of("name", "name,", "name,ASC", "name,Desc", "name,up", "name,asc,x"))
		{
			assertEquals("name", refused("", "sort", List.of(bad)).field());
		}
		for (final String bad : List.of(",asc", "", "a b,asc", "<x>,asc"))
		{
			assertEquals("sort", refused(bad, "sort", List.of(bad)).field());
		}
	}

	@Test
	public void unknownSortFieldIsNamedWhenItIsASafeName()
	{
		final CockpitApiException e = refused("", "sort", List.of("secret,asc"));
		assertEquals("secret", e.field());
		assertTrue(e.getMessage().contains("secret"));
		assertTrue(e.getMessage().contains("not sortable"));
	}

	@Test
	public void unknownSortFieldThatIsNotASafeNameIsNotEchoed()
	{
		final CockpitApiException e = refused("<script>", "sort", List.of("<script>,asc"));
		assertEquals("sort", e.field());
	}

	@Test
	public void duplicateSortFieldIsRefused()
	{
		final CockpitApiException e = refused("", "sort", List.of("name,asc", "name,desc"));
		assertEquals("name", e.field());
		assertTrue(e.getMessage().contains("repeated"));
	}

	@Test
	public void repeatedFilterValuesAreKept()
	{
		final ListQuery q = parse("status", List.of("stuck", "failed"));
		assertEquals(Map.of("status", List.of("stuck", "failed")), q.filters());
	}

	@Test
	public void blankValuesAreDroppedAndBlankOnlyFilterIsAbsent()
	{
		final ListQuery q = parse("status", List.of(" stuck ", " ", ""), "store", List.of("", "  "));
		assertEquals(Map.of("status", List.of("stuck")), q.filters());
	}

	@Test
	public void unknownFilterParameterNamesItself()
	{
		final CockpitApiException e = refused("1", "bogus", List.of("1"));
		assertEquals("bogus", e.field());
	}

	@Test
	public void oddParameterNameFallsBackToQuery()
	{
		final CockpitApiException e = refused("a b", "a b", List.of("x"));
		assertEquals("query", e.field());
	}

	@Test
	public void pagingStillValidated()
	{
		final CockpitApiException e = refused("101", "pageSize", List.of("101"));
		assertEquals("pageSize", e.field());
	}

	@Test
	public void pagingParametersAreNotFilters()
	{
		final ListQuery q = parse("pageNumber", List.of("2"), "next", List.of("tok"), "status", List.of("ok"));
		assertEquals(2, q.page().pageNumber());
		assertEquals("tok", q.page().next());
		assertEquals(Map.of("status", List.of("ok")), q.filters());
	}
}
