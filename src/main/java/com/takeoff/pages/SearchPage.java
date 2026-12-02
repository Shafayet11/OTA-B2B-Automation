package com.takeoff.pages;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.options.AriaRole;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The flight search form on "/search" (after login). Origin/destination/date
 * are popover pickers, not plain inputs - locators confirmed against the
 * live site. Submitting navigates to "/flights?..." with the results list.
 *
 * Each result card offers two ways to book: a direct "Select" button on a
 * specific booking class ("Regular" fare - {@link #selectResult}), or a
 * "View Price" button that opens a fare-family comparison modal (Economy
 * Lite/Saver/Value/Flex, etc. - "Branded" fare - {@link #selectFirstBrandedFare}).
 * Both proceed to the same traveler-details step (see BookingPage).
 */
public class SearchPage extends BasePage {

    private final Locator originButton;
    private final Locator destinationButton;
    private final Locator dateButton;
    private final Locator locationSearchInput;
    private final Locator searchSubmitButton;
    private final Locator flightDetailsLinks;
    private final Locator selectButtons;
    private final Locator viewPriceButtons;
    private final Locator airlineCodeInput;

    public SearchPage(Page page) {
        super(page);
        this.originButton = page.locator("button:has-text('Leaving From')");
        this.destinationButton = page.locator("button:has-text('Going To')");
        this.dateButton = page.locator("button", new Page.LocatorOptions().setHasText(Pattern.compile("^\\d{1,2} \\w{3} \\d{4}")));
        this.locationSearchInput = page.locator("input[placeholder='Type the airport name, code, city or country']");
        this.searchSubmitButton = page.locator("button[type='button']")
                .filter(new Locator.FilterOptions().setHasText(Pattern.compile("^\\s*Search\\s*$")));
        this.flightDetailsLinks = page.locator("text=Flight Details");
        this.selectButtons = page.locator("button:has-text('Select')");
        this.viewPriceButtons = page.locator("button:has-text('View Price')");
        this.airlineCodeInput = page.locator("input[placeholder='Example: BS, VQ, TK']");
    }

    /** Runs a full one-way search: origin, destination, date, then submits. */
    public void searchOneWayFlight(String originQuery, String originCode,
                                    String destinationQuery, String destinationCode,
                                    LocalDate departureDate) {
        searchOneWayFlight(originQuery, originCode, destinationQuery, destinationCode, departureDate, null);
    }

    /**
     * Same as {@link #searchOneWayFlight(String, String, String, String, LocalDate)},
     * but narrows results to one airline code (e.g. "BS" for US-Bangla) via the
     * search form's own airline filter. Which airlines actually fly a given
     * route/date isn't stable - e.g. DAC-DXB has come back Emirates-only
     * (non-refundable NDC fares, no Branded "View Price" option) on some
     * dates and US-Bangla on others - so callers that depend on a specific
     * airline's fare behavior (Refund needs a refundable fare) should filter
     * explicitly rather than assume index 0 is bookable the same way every day.
     */
    public void searchOneWayFlight(String originQuery, String originCode,
                                    String destinationQuery, String destinationCode,
                                    LocalDate departureDate, String airlineCode) {
        selectOrigin(originQuery, originCode);
        selectDestination(destinationQuery, destinationCode);
        selectDepartureDate(departureDate);
        if (airlineCode != null && !airlineCode.isEmpty()) {
            airlineCodeInput.fill(airlineCode);
        }
        submitSearch();
    }

    public void selectOrigin(String query, String airportCode) {
        selectAirport(originButton, query, airportCode);
    }

    public void selectDestination(String query, String airportCode) {
        selectAirport(destinationButton, query, airportCode);
    }

    /**
     * Opening the "Going To" picker right after selecting "Leaving From" can
     * silently fail to open at all, or open and then auto-close on its own
     * well under a second later, before the typed query's results ever have
     * a chance to render (confirmed by exploration: a live diagnostic saw it
     * stay open anywhere from under 200ms to ~950ms across otherwise
     * identical runs, with no consistent trigger found - not a stability/
     * timing issue fixable by waiting longer on any single step). Retrying
     * the whole open-fill-select sequence from scratch, rather than any one
     * step within it, is what actually gets past it.
     */
    private void selectAirport(Locator trigger, String query, String airportCode) {
        PlaywrightException lastFailure = null;
        for (int attempt = 0; attempt < 6; attempt++) {
            try {
                page.keyboard().press("Escape");
                trigger.click();
                // The previous picker's input can stay mounted (hidden), so scope to the one just opened.
                locationSearchInput.last().fill(query, new Locator.FillOptions().setTimeout(3000));
                page.locator("button", new Page.LocatorOptions().setHasText(airportCode)).first()
                        .click(new Locator.ClickOptions().setTimeout(3000));
                return;
            } catch (PlaywrightException e) {
                lastFailure = e;
            }
        }
        throw lastFailure;
    }

    /**
     * The date picker is a react-day-picker calendar showing the current and
     * next month side by side, but the second (right) panel is rendered
     * aria-hidden until "Next Month" is clicked - only then does it become
     * part of the accessibility tree that getByRole can find. Only supports
     * dates within the next month, which is all these tests need.
     *
     * <p>Opening this picker right after the destination one can suffer the
     * same auto-close-shortly-after-open behavior described on
     * {@link #selectAirport} - retrying the whole open-navigate-pick sequence
     * from scratch is what gets past it there too.
     */
    public void selectDepartureDate(LocalDate date) {
        // Note: Pattern.quote() wraps the string in Java's \Q..\E syntax, which
        // is meaningless to the JS regex engine Playwright actually matches
        // against - the text here has no regex metacharacters, so build the
        // pattern as a plain string instead.
        String monthFull = date.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH);
        Pattern target = Pattern.compile(monthFull + " " + date.getDayOfMonth() + "(st|nd|rd|th), " + date.getYear());
        Locator dayButton = page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName(target)).first();

        PlaywrightException lastFailure = null;
        for (int attempt = 0; attempt < 6; attempt++) {
            try {
                page.keyboard().press("Escape");
                dateButton.click();
                clickResilient(page.locator("button[aria-label='Go to the Next Month']"));
                clickResilient(dayButton);
                page.keyboard().press("Escape");
                return;
            } catch (PlaywrightException e) {
                lastFailure = e;
            }
        }
        throw lastFailure;
    }

    public void submitSearch() {
        searchSubmitButton.click();
        flightDetailsLinks.first().waitFor();
    }

    public int resultsCount() {
        return flightDetailsLinks.count();
    }

    /** Clicks the Nth bookable fare's "Select" button (Regular fare), proceeding to the traveler-details step. */
    public void selectResult(int index) {
        selectButtons.nth(index).click();
    }

    /**
     * Opens the first flight card's "View Price" fare-family modal (Branded
     * fare) and continues with whichever option is pre-selected (the
     * "Recommended" tier), proceeding to the traveler-details step.
     */
    public void selectFirstBrandedFare() {
        viewPriceButtons.first().click();
        page.locator("[role=dialog]", new Page.LocatorOptions().setHasText("Choose a fare option"))
                .getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Continue"))
                .click();
    }
}
