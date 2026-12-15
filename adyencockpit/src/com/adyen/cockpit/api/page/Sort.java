package com.adyen.cockpit.api.page;

/**
 * One key of a sort: a field the route allows and a direction. Parsed from {@code sort=<field>,asc|desc} by
 * {@link ListQuery}.
 */
public record Sort(String field, Direction direction)
{
	public enum Direction
	{
		ASC, DESC
	}
}
