"""Drives the real stack in Chrome: browse, search, add to cart, pay, watch the order finish."""
from playwright.sync_api import sync_playwright, expect

with sync_playwright() as p:
    browser = p.chromium.launch(executable_path="/usr/bin/google-chrome")
    page = browser.new_page(viewport={"width": 1100, "height": 750})
    errors = []
    page.on("pageerror", lambda e: errors.append(str(e)))
    page.goto("http://localhost:4173")
    page.get_by_label("Search products").fill("charger")
    expect(page.get_by_role("listitem")).to_have_count(1)
    page.get_by_label("Add USB-C charger").click()
    page.get_by_label("Add USB-C charger").click()
    page.get_by_label("Search products").fill("")
    page.get_by_label("Add Wireless mouse").click()
    expect(page.get_by_text("Total $79.50")).to_be_visible()
    page.get_by_label("Your name").fill("Ana")
    page.get_by_role("button", name="Place order").click()
    expect(page.get_by_text("Your cart is empty.")).to_be_visible()
    # payment is declined about 1 time in 20, so either ending is a finished order
    expect(page.get_by_text("Packed and ready").or_(page.get_by_text("Payment failed"))).to_have_count(2, timeout=30000)
    page.screenshot(path="/tmp/om/shop.png")
    page.set_viewport_size({"width": 390, "height": 800})
    assert page.evaluate("document.documentElement.scrollWidth <= 390"), "page scrolls sideways on a phone"
    assert not errors, errors
    browser.close()
    print("browser run passed")
