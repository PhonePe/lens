function toggleSwitch(button) {
    button.setAttribute('aria-checked', String(button.getAttribute('aria-checked') !== 'true'));
}

const layers = document.getElementById('layers');
layers.addEventListener('click', () => toggleSwitch(layers));

const workbench = document.querySelector('.workbench');
const parts = workbench.querySelector('.parts');
const integrated = document.getElementById('integrated');
const edit = document.getElementById('edit');
const text = document.getElementById('part-text');
const choice = document.getElementById('part-choice');
const apply = edit.querySelector('button');
const message = document.getElementById('demo-message');
const notice = message.textContent;
const examples = {
    screen: {
        tool: 'Layout Inspector', field: 'title.text', suggestion: 'Discover',
        description: 'Preview a new TextView title without changing your source code.'
    },
    state: {
        tool: 'State Watcher', field: 'trailName', suggestion: 'Cedar Pass',
        description: 'The ViewModel holds the trail name in memory. The screen observes this field.'
    },
    database: {
        tool: 'Database', field: 'trails.region', suggestion: 'Rockies',
        description: 'This app reloads the trail region from its SQLite row after each edit.'
    },
    preferences: {
        tool: 'SharedPreferences', field: 'theme', suggestion: 'Dark', options: true,
        description: 'The app reads its saved theme here. Switch between day and night on the phone.'
    },
    datastore: {
        tool: 'DataStore', field: 'distanceUnit', suggestion: 'mi', options: true,
        description: 'A typed preference sets the distance unit for every trail.'
    },
    cache: {
        tool: 'Cache Browser',
        description: 'Remove the cached trail photo to see how this app handles a missing image.'
    }
};

// The diagram edits only its own sample values, never a connected device.
const reading = key => workbench.querySelector(`input[value="${key}"] ~ .reading span`);
const initial = Object.fromEntries(Object.keys(examples).map(key => [key, reading(key).textContent]));
const selectedPart = () => workbench.querySelector('.part input:checked').value;
const editField = () => choice.hidden ? text : choice;

function drawPhone() {
    const distance = reading('datastore').textContent === 'km' ? '8 km' : '5 mi';
    const labels = {
        'trail-title': reading('screen').textContent,
        'trail-name': reading('state').textContent,
        'trail-details': `${reading('database').textContent} / ${distance}`
    };
    for (const [id, value] of Object.entries(labels)) {
        const label = document.getElementById(id);
        label.textContent = value;
        label.removeAttribute('textLength');
        if (label.getComputedTextLength() > 184) label.setAttribute('textLength', '184');
    }
    workbench.dataset.theme = reading('preferences').textContent;
    workbench.classList.toggle('empty-cache', reading('cache').textContent !== initial.cache);
}

function updateAction() {
    const key = selectedPart();
    const current = reading(key).textContent;
    const caption = apply.querySelector('span');
    if (key === 'cache') {
        apply.disabled = current !== initial.cache;
        caption.textContent = apply.disabled ? 'File removed' : 'Remove file';
    } else {
        apply.disabled = editField().value.trim() === current;
        caption.textContent = apply.disabled ? 'No change' : 'Apply change';
        if (workbench.classList.contains('applied')) caption.textContent = 'Applied';
    }
}

function clearResult() {
    workbench.classList.remove('applied');
    message.textContent = notice;
}

function inspectPart() {
    const key = selectedPart();
    const example = examples[key];
    const connected = integrated.getAttribute('aria-checked') === 'true';
    const value = reading(key);
    clearResult();
    workbench.querySelector('.bridge').setAttribute('aria-hidden', String(!connected));
    workbench.querySelector('.address span').textContent = connected ? 'localhost:8081' : 'Not connected';
    document.getElementById('part-tool').textContent = connected ? example.tool : value.previousElementSibling.textContent;
    document.getElementById('part-description').textContent = example.description;
    workbench.querySelector('.app-only').hidden = connected;
    edit.hidden = !connected;

    const field = example.options ? choice : text;
    for (const control of [text, choice]) {
        control.hidden = control !== field;
        control.disabled = !connected || control.hidden;
    }
    const label = document.getElementById('part-field');
    label.htmlFor = field.id;
    label.textContent = key === 'cache' ? 'Cached file' : `Set ${example.field} to`;
    text.readOnly = key === 'cache';
    if (example.options) choice.replaceChildren(new Option(initial[key]), new Option(example.suggestion));
    const suggestion = value.textContent === initial[key] ? example.suggestion : initial[key];
    field.value = text.readOnly ? value.textContent : suggestion;
    updateAction();
}

if (window.matchMedia('(prefers-reduced-motion: no-preference)').matches) {
    const unfold = new IntersectionObserver(([entry]) => {
        if (entry.intersectionRatio < .2) return;
        parts.classList.remove('stacked');
        unfold.disconnect();
    }, { threshold: .2 });
    parts.classList.add('stacked');
    unfold.observe(parts);
}
parts.addEventListener('change', inspectPart);
integrated.addEventListener('click', () => {
    toggleSwitch(integrated);
    inspectPart();
});
document.getElementById('show-lens').addEventListener('click', () => {
    integrated.click();
    editField().focus();
});
edit.addEventListener('input', () => {
    clearResult();
    updateAction();
});
edit.addEventListener('submit', event => {
    event.preventDefault();
    const key = selectedPart();
    const value = reading(key);
    value.textContent = key === 'cache' ? 'Empty' : editField().value.trim();
    editField().value = value.textContent;
    drawPhone();
    workbench.classList.add('applied');
    updateAction();
    message.textContent = key === 'cache' ? `Removed ${initial.cache} from the sample cache.`
        : `Updated ${examples[key].field} to ${value.textContent} on the sample phone.`;
});
document.getElementById('reset-demo').addEventListener('click', () => {
    for (const [key, value] of Object.entries(initial)) reading(key).textContent = value;
    workbench.querySelector('.part input[checked]').checked = true;
    integrated.setAttribute('aria-checked', 'true');
    drawPhone();
    inspectPart();
});
inspectPart();

const menu = document.getElementById('menu');
const chapters = document.getElementById('chapters');
const navigation = [...document.querySelectorAll('nav')].map(nav => [...nav.querySelectorAll('a')]);

function toggleMenu(open) {
    menu.setAttribute('aria-expanded', String(open));
    chapters.classList.toggle('open', open);
    if (open) (chapters.querySelector('[aria-current]') || chapters.querySelector('a')).focus();
}

menu.addEventListener('click', () => toggleMenu(!chapters.classList.contains('open')));
window.matchMedia('(max-width: 900px)').addEventListener('change', () => toggleMenu(false));
function closeOutsideMenu(event) {
    if (chapters.classList.contains('open') && !menu.contains(event.target) && !chapters.contains(event.target)) {
        toggleMenu(false);
    }
}
document.addEventListener('focusin', closeOutsideMenu);
document.addEventListener('keydown', event => {
    if (event.key === 'Escape' && chapters.classList.contains('open')) {
        toggleMenu(false);
        menu.focus({ preventScroll: true });
    }
});

function openGuide(hash) {
    const target = document.getElementById(hash.slice(1));
    if (target instanceof HTMLDetailsElement) target.open = true;
}

document.addEventListener('click', event => {
    closeOutsideMenu(event);
    const link = event.target.closest('a[href^="#"]');
    if (!link || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
    if (chapters.contains(link)) toggleMenu(false);
    openGuide(link.hash);
});
window.addEventListener('hashchange', () => openGuide(location.hash));
openGuide(location.hash);

function highlightChapter() {
    const atEnd = window.scrollY + window.innerHeight >= document.documentElement.scrollHeight - 1;
    const top = parseFloat(getComputedStyle(document.documentElement).scrollPaddingTop);
    const position = link => document.querySelector(link.hash).getBoundingClientRect().top;
    for (const links of navigation) {
        const active = atEnd
            ? links.find(link => link.hash === location.hash && position(link) >= top - 1) || links.at(-1)
            : links.findLast(link => position(link) <= top + 1);
        const previous = links.find(link => link.hasAttribute('aria-current'));
        if (previous === active) continue;
        previous?.removeAttribute('aria-current');
        active?.setAttribute('aria-current', 'location');
    }
}
window.addEventListener('scroll', highlightChapter, { passive: true });
window.addEventListener('resize', highlightChapter);
window.addEventListener('hashchange', highlightChapter);
highlightChapter();

const presentation = document.getElementById('presentation');
const slides = [document.getElementById('dashboard'), ...document.querySelectorAll('[data-slide]:not(#dashboard)')];
let currentSlide;

const loupe = document.createElement('i');
loupe.className = 'loupe';
loupe.setAttribute('aria-hidden', 'true');

function magnify(event) {
    const image = event.currentTarget;
    if (event.pointerType !== 'mouse' || !image.naturalWidth) return;
    if (image.nextElementSibling !== loupe) {
        loupe.style.backgroundImage = `url("${image.currentSrc}")`;
        image.after(loupe);
    }

    // Center the original screenshot pixel under the pointer in the scaled preview.
    const { left, top, width, height } = image.getBoundingClientRect();
    const x = event.clientX - left;
    const y = event.clientY - top;
    loupe.style.transform = `translate(${x}px, ${y}px)`;
    loupe.style.backgroundPosition = `calc(var(--radius) - ${x * image.naturalWidth / width}px)
                                      calc(var(--radius) - ${y * image.naturalHeight / height}px)`;
}

function showSlide(index) {
    loupe.remove();
    currentSlide = (index + slides.length) % slides.length;
    const figure = slides[currentSlide];
    const image = figure.querySelector('.shot img');
    const slide = presentation.querySelector('img');
    slide.src = image.src;
    slide.alt = image.alt;
    presentation.querySelector('a').href = image.src;
    document.getElementById('slide-title').textContent = `${currentSlide + 1} / ${slides.length} - ${figure.dataset.slide}`;
    if (!presentation.open) presentation.showModal();
}

slides.forEach((figure, index) => {
    const shot = figure.querySelector('.shot');
    const image = shot.querySelector('img');
    image.addEventListener('pointermove', magnify);
    image.addEventListener('pointerleave', () => loupe.remove());
    shot.addEventListener('click', event => {
        if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
        event.preventDefault();
        showSlide(index);
    });
});
document.getElementById('present').addEventListener('click', () => showSlide(0));
document.getElementById('previous').addEventListener('click', () => showSlide(currentSlide - 1));
document.getElementById('next').addEventListener('click', () => showSlide(currentSlide + 1));
presentation.addEventListener('keydown', event => {
    if (event.key === 'ArrowLeft') showSlide(currentSlide - 1);
    if (event.key === 'ArrowRight') showSlide(currentSlide + 1);
});

const search = document.getElementById('search');
const filters = document.querySelectorAll('[data-filter]');
const rows = document.querySelectorAll('#catalog [data-group]');
const empty = document.getElementById('empty');

function filterTasks() {
    const query = search.value.trim().toLowerCase();
    const group = document.querySelector('[data-filter][aria-pressed="true"]').dataset.filter;
    let hasMatch = false;
    for (const row of rows) {
        const matches = (!group || row.dataset.group === group) && row.textContent.toLowerCase().includes(query);
        row.hidden = !matches;
        if (matches) hasMatch = true;
    }
    empty.hidden = hasMatch;
}

search.addEventListener('input', filterTasks);
for (const filter of filters) {
    filter.addEventListener('click', () => {
        for (const item of filters) item.setAttribute('aria-pressed', String(item === filter));
        filterTasks();
    });
}
empty.querySelector('button').addEventListener('click', () => {
    search.value = '';
    filters[0].click();
    search.focus();
});

const manualCopy = document.getElementById('manual-copy');
function enableCopy(button, source) {
    const label = button.querySelector('span') || button;
    const original = label.textContent;
    const isPrompt = button.hasAttribute('data-copy-prompt');
    let reset;
    button.addEventListener('click', async () => {
        clearTimeout(reset);
        try {
            await navigator.clipboard.writeText(source.textContent);
            if (isPrompt) manualCopy.hidden = true;
            label.textContent = isPrompt ? 'Prompt copied' : 'Copied';
        } catch (error) {
            console.warn('Clipboard unavailable; copy the selected text manually.', error);
            if (isPrompt) {
                document.getElementById('prompt').open = true;
                manualCopy.hidden = false;
            }
            source.focus();
            window.getSelection().selectAllChildren(source);
            if (isPrompt) manualCopy.scrollIntoView({ block: 'start' });
            label.textContent = 'Copy manually';
        }
        reset = setTimeout(() => { label.textContent = original; }, 3000);
    });
}

for (const button of document.querySelectorAll('[data-copy-prompt]')) {
    enableCopy(button, document.getElementById('agent-prompt'));
}

for (const code of document.querySelectorAll('pre > code')) {
    const copy = document.createElement('button');
    copy.className = 'copy';
    copy.type = 'button';
    copy.textContent = 'Copy';
    copy.setAttribute('aria-live', 'polite');
    code.tabIndex = -1;
    code.before(copy);
    enableCopy(copy, code);
}
