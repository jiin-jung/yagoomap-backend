const state = {
    places: [],
    selectedId: null
};

const teamFilter = document.querySelector("#teamFilter");
const districtFilter = document.querySelector("#districtFilter");
const keywordFilter = document.querySelector("#keywordFilter");
const districtChips = document.querySelector("#districtChips");
const placeList = document.querySelector("#placeList");
const placeCount = document.querySelector("#placeCount");
const markerLayer = document.querySelector("#markerLayer");
const placeDetail = document.querySelector("#placeDetail");
const reportDialog = document.querySelector("#reportDialog");
const reportForm = document.querySelector("#reportForm");
const reportStatus = document.querySelector("#reportStatus");
const reportPhotoInput = reportForm.elements.images;
const reportPreview = document.querySelector("#reportPreview");
const reportSubmit = reportForm.querySelector('[type="submit"]');

const markerPositions = new Map([
    [1, [18, 28]],
    [2, [69, 32]],
    [3, [42, 56]],
    [4, [16, 58]],
    [5, [53, 43]]
]);

async function init() {
    await loadFilters();
    await loadPlaces();

    teamFilter.addEventListener("change", async () => {
        await loadFilters();
        await loadPlaces();
    });
    districtFilter.addEventListener("change", loadPlaces);
    keywordFilter.addEventListener("input", debounce(loadPlaces, 140));
}

async function loadFilters() {
    const params = new URLSearchParams();
    if (teamFilter.value) {
        params.set("team", teamFilter.value);
    }

    const response = await fetch(`/api/place-filters?${params}`);
    const filters = await response.json();

    renderOptions(teamFilter, filters.teams, "전체 구단", teamFilter.value);
    document.querySelector("#reportTeams").replaceChildren(...filters.teams.map(team => new Option(team, team)));
    renderOptions(districtFilter, filters.districts, "전체 지역", districtFilter.value);
    renderDistrictChips(filters.districts);
}

async function loadPlaces() {
    const params = new URLSearchParams();
    if (teamFilter.value) {
        params.set("team", teamFilter.value);
    }
    if (districtFilter.value) {
        params.set("district", districtFilter.value);
    }
    if (keywordFilter.value.trim()) {
        params.set("keyword", keywordFilter.value.trim());
    }

    const response = await fetch(`/api/places?${params}`);
    state.places = await response.json();
    state.selectedId = state.places.some(place => place.id === state.selectedId)
            ? state.selectedId
            : state.places[0]?.id ?? null;

    renderPlaces();
    renderMarkers();
    renderDetail();
    syncActiveChip();
}

function renderOptions(select, values, placeholder, selectedValue) {
    select.replaceChildren(new Option(placeholder, ""));
    values.forEach(value => select.add(new Option(value, value)));
    select.value = values.includes(selectedValue) ? selectedValue : "";
}

function renderDistrictChips(values) {
    districtChips.replaceChildren();
    const chips = ["전체", ...values];

    chips.forEach(value => {
        const button = document.createElement("button");
        button.type = "button";
        button.className = "chip";
        button.textContent = value;
        button.dataset.value = value === "전체" ? "" : value;
        button.addEventListener("click", () => {
            districtFilter.value = button.dataset.value;
            loadPlaces();
        });
        districtChips.append(button);
    });

    syncActiveChip();
}

function syncActiveChip() {
    districtChips.querySelectorAll(".chip").forEach(chip => {
        chip.classList.toggle("active", chip.dataset.value === districtFilter.value);
    });
}

function renderPlaces() {
    placeCount.textContent = state.places.length;
    placeList.replaceChildren();

    if (state.places.length === 0) {
        const empty = document.createElement("p");
        empty.className = "empty";
        empty.textContent = "조건에 맞는 장소가 없습니다.";
        placeList.append(empty);
        return;
    }

    state.places.forEach(place => {
        const button = document.createElement("button");
        button.type = "button";
        button.className = `place-card${place.id === state.selectedId ? " active" : ""}`;
        button.addEventListener("click", () => selectPlace(place.id));
        button.innerHTML = `
            <div class="place-thumb"></div>
            <div class="place-info">
                <h2>${escapeHtml(place.name)}</h2>
                <div class="meta-row">
                    <span>${escapeHtml(place.district)}</span>
                    <span>|</span>
                    <span>${escapeHtml(place.distanceMeters)}m</span>
                </div>
                <p class="address">${escapeHtml(place.note)}</p>
                <div class="meta-row">
                    <span class="star">★ ${place.rating.toFixed(1)}</span>
                    <span>(${escapeHtml(place.reviewCount)})</span>
                </div>
            </div>
        `;
        placeList.append(button);
    });
}

function renderMarkers() {
    markerLayer.replaceChildren();

    state.places.forEach(place => {
        const [left, top] = markerPositions.get(place.id) ?? [50, 50];
        const button = document.createElement("button");
        button.type = "button";
        button.className = `marker${place.id === state.selectedId ? " active" : ""}`;
        button.style.left = `${left}%`;
        button.style.top = `${top}%`;
        button.addEventListener("click", () => selectPlace(place.id));
        button.innerHTML = `
            <span class="pin"><span>T</span></span>
            <span class="marker-bubble">
                <strong>${escapeHtml(place.name)}</strong>
                <span>${escapeHtml(place.district)} | ${escapeHtml(place.distanceMeters)}m</span>
                <span class="star">★ ${place.rating.toFixed(1)}</span>
            </span>
        `;
        markerLayer.append(button);
    });
}

function renderDetail() {
    const place = state.places.find(item => item.id === state.selectedId);
    if (!place) {
        placeDetail.innerHTML = `<p class="empty">지도나 목록에서 장소를 선택하세요.</p>`;
        return;
    }

    placeDetail.innerHTML = `
        <div class="detail-thumb"></div>
        <div>
            <span class="badge">추천</span>
            <h2>${escapeHtml(place.name)}</h2>
            <div class="meta-row">
                <span>${escapeHtml(place.district)}역</span>
                <span>|</span>
                <span>${escapeHtml(place.distanceMeters)}m</span>
            </div>
            <p class="note">${escapeHtml(place.note)}</p>
            <div class="tag-row">
                ${place.tags.slice(0, 3).map(tag => `<span class="tag">${escapeHtml(tag)}</span>`).join("")}
            </div>
            <div class="meta-row">
                <span class="star">★ ${place.rating.toFixed(1)}</span>
                <span>(${escapeHtml(place.reviewCount)})</span>
                <span>|</span>
                <span>리뷰 보기</span>
            </div>
            <div class="photo-strip"></div>
        </div>
        <div class="detail-actions">
            <a href="${escapeHtml(naverMapSearchUrl(place))}" target="_blank" rel="noreferrer">길찾기</a>
        </div>
    `;
    loadPlacePhotos(place.id, placeDetail.querySelector(".photo-strip"));
}

async function loadPlacePhotos(placeId, container) {
    try {
        const response = await fetch(`/api/places/${encodeURIComponent(placeId)}`);
        if (!response.ok) {
            throw new Error();
        }
        const {photos = []} = await response.json();
        container.innerHTML = photos.map((photo, index) => `
            <a href="${escapeHtml(photo)}" target="_blank" rel="noopener">
                <img src="${escapeHtml(photo)}" alt="장소 사진 ${index + 1} 크게 보기 (새 탭)">
            </a>
        `).join("");
    } catch {
        container.textContent = "장소 사진을 불러오지 못했습니다.";
    }
}

function naverMapSearchUrl(place) {
    const query = [place.name, place.address].filter(Boolean).join(" ");
    return `https://map.naver.com/p/search/${encodeURIComponent(query)}`;
}

function selectPlace(id) {
    state.selectedId = id;
    renderPlaces();
    renderMarkers();
    renderDetail();
}

function debounce(callback, delay) {
    let timerId;
    return (...args) => {
        window.clearTimeout(timerId);
        timerId = window.setTimeout(() => callback(...args), delay);
    };
}

function clearReportPreview() {
    reportPreview.querySelectorAll("img").forEach(image => URL.revokeObjectURL(image.src));
    reportPreview.replaceChildren();
}

reportPhotoInput.addEventListener("change", () => {
    clearReportPreview();
    const files = [...reportPhotoInput.files];
    const error = files.length > 3 ? "사진은 최대 3장까지 첨부할 수 있습니다."
            : files.some(file => file.size > 5 * 1024 * 1024) ? "사진은 장당 5MB 이하여야 합니다." : "";
    reportPhotoInput.setCustomValidity(error);
    reportStatus.textContent = error;
    if (error) {
        reportPhotoInput.reportValidity();
        return;
    }
    files.forEach((file, index) => {
        const image = document.createElement("img");
        image.src = URL.createObjectURL(file);
        image.alt = `첨부 사진 ${index + 1} 미리보기`;
        reportPreview.append(image);
    });
});

reportForm.addEventListener("submit", async event => {
    event.preventDefault();
    if (reportSubmit.disabled) {
        return;
    }
    const data = new FormData(reportForm);
    const team = data.get("team").trim();
    const report = {
        placeName: data.get("placeName").trim(),
        address: data.get("address").trim(),
        team,
        teamId: state.places.find(place => place.team === team)?.teamId ?? 0,
        content: data.get("content").trim(),
        referenceLink: data.get("referenceLink").trim()
    };
    const body = new FormData();
    body.append("report", new Blob([JSON.stringify(report)], {type: "application/json"}));
    [...reportPhotoInput.files].forEach(file => body.append("images", file));

    reportSubmit.disabled = true;
    reportStatus.textContent = "제보를 보내는 중입니다.";
    try {
        const response = await fetch("/api/reports", {method: "POST", body});
        if (!response.ok) {
            const error = await response.json().catch(() => ({}));
            reportStatus.textContent = error.errors?.map(field => field.message).join(" ")
                    || error.message || "제보를 보내지 못했습니다.";
            return;
        }
        reportForm.reset();
        clearReportPreview();
        reportStatus.textContent = "제보가 접수되었습니다.";
    } catch {
        reportStatus.textContent = "제보를 보내지 못했습니다. 다시 시도해 주세요.";
    } finally {
        reportSubmit.disabled = false;
    }
});

document.querySelector("#openReport").addEventListener("click", () => reportDialog.showModal());
document.querySelector("#closeReport").addEventListener("click", () => reportDialog.close());

init();
