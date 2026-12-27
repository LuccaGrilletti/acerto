/*
 * Acerto: behaviour shared by the pages, loaded with "defer" from this origin (the content security
 * policy allows no inline scripts). Pages opt in through data attributes, so no page needs a script
 * of its own. The server validates every form again: nothing here is a rule, only help.
 */

/** Account menu: a click outside or Escape closes it. */
function setUpAccountMenu(menu) {
    document.addEventListener("click", (event) => {
        if (!menu.contains(event.target)) {
            menu.open = false;
        }
    });
    menu.addEventListener("keydown", (event) => {
        if (event.key === "Escape" && menu.open) {
            menu.open = false;
            menu.querySelector("summary").focus();
        }
    });
}

/** data-exclusive: checking one box of the group clears the others; none may stay checked. */
function setUpExclusiveChoices(group) {
    group.addEventListener("change", ({target}) => {
        if (target.type !== "checkbox" || !target.checked) {
            return;
        }
        group.querySelectorAll('input[type="checkbox"]').forEach((box) => {
            if (box !== target) {
                box.checked = false;
            }
        });
    });
}

/**
 * data-shown-when="field=value": the part of the form that only matters for one answer. Hidden
 * fields are disabled too, so they are neither validated by the browser nor sent.
 */
function setUpConditionalPart(part) {
    const [field, value] = part.dataset.shownWhen.split("=");
    const form = part.closest("form");
    const update = () => {
        const shown = new FormData(form).get(field) === value;
        part.hidden = !shown;
        part.querySelectorAll("input, select, textarea").forEach((input) => {
            input.disabled = !shown;
        });
    };
    form.addEventListener("change", update);
    update();
}

/** data-order-item: shows only the options that the chosen dish allows. */
function setUpOrderItem(item) {
    const dish = item.querySelector("select");
    const update = () => {
        const allowed = (dish.selectedOptions[0]?.dataset.options ?? "").split(" ");
        item.querySelectorAll('input[type="checkbox"]').forEach((box) => {
            const available = allowed.includes(box.value);
            box.closest("label").hidden = !available;
            if (!available) {
                box.checked = false;
            }
        });
    };
    dish.addEventListener("change", update);
    update();
}

// "pageshow" runs after the browser restores what was typed, also when going back to a page.
window.addEventListener("pageshow", (event) => {
    if (event.persisted) {
        return; // The page comes back as it was, with its listeners.
    }
    document.querySelectorAll("details.account").forEach(setUpAccountMenu);
    document.querySelectorAll("[data-exclusive]").forEach(setUpExclusiveChoices);
    document.querySelectorAll("[data-shown-when]").forEach(setUpConditionalPart);
    document.querySelectorAll("[data-order-item]").forEach(setUpOrderItem);
});
