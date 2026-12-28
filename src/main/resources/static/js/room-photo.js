// 모임방 사진. 보내기 전에 브라우저에서 줄이고, 대화에 그린다. 모임방과 펫이 함께 쓴다.
//
// 서버는 사진을 DB에 두므로 크기를 아껴야 한다. 고른 사진을 긴 변 1280px 안의 JPEG로 다시 그려서 보낸다.
// 다시 그리면서 사진에 묻어 있던 촬영 위치 같은 부가 정보(EXIF)도 빠진다.
(() => {
  'use strict';

  const MAX_SIDE = 1280;
  const MAX_BYTES = 400000; // 서버는 한 장에 600KB까지 받는다
  const QUALITIES = [0.82, 0.7, 0.58];

  const decode = async (file) => {
    if (window.createImageBitmap) {
      try {
        return await createImageBitmap(file, { imageOrientation: 'from-image' });
      } catch (error) { /* 아래 방법으로 다시 */ }
    }
    return new Promise((resolve, reject) => {
      const url = URL.createObjectURL(file);
      const image = new Image();
      image.onload = () => { URL.revokeObjectURL(url); resolve(image); };
      image.onerror = () => { URL.revokeObjectURL(url); reject(new Error('decode')); };
      image.src = url;
    });
  };
  const toBlob = (canvas, quality) => new Promise((resolve) => canvas.toBlob(resolve, 'image/jpeg', quality));

  // 고른 파일을 보낼 수 있는 사진으로 만든다. { blob, width, height }. 그림이 아니거나 열 수 없으면 실패한다.
  const prepare = async (file) => {
    if (!file || !/^image\//.test(file.type)) throw new Error('not-image');
    const source = await decode(file);
    const fullWidth = source.naturalWidth || source.width;
    const fullHeight = source.naturalHeight || source.height;
    if (!fullWidth || !fullHeight) throw new Error('decode');
    let scale = Math.min(1, MAX_SIDE / Math.max(fullWidth, fullHeight));
    try {
      for (let attempt = 0; attempt < 4; attempt += 1) {
        const width = Math.max(1, Math.round(fullWidth * scale));
        const height = Math.max(1, Math.round(fullHeight * scale));
        const canvas = document.createElement('canvas');
        canvas.width = width;
        canvas.height = height;
        const context = canvas.getContext('2d');
        context.fillStyle = '#fff'; // 투명한 그림은 흰 바탕으로
        context.fillRect(0, 0, width, height);
        context.drawImage(source, 0, 0, width, height);
        for (const quality of QUALITIES) {
          const blob = await toBlob(canvas, quality);
          if (blob && blob.size <= MAX_BYTES) return { blob, width, height };
        }
        scale *= 0.75; // 그래도 크면 더 줄인다
      }
    } finally {
      if (source.close) source.close();
    }
    throw new Error('too-large');
  };

  const problem = (error) => (error && error.message === 'not-image' ? '사진 파일만 보낼 수 있어요.'
    : error && error.message === 'too-large' ? '사진이 너무 커서 줄일 수 없어요. 다른 사진으로 해 보세요.'
      : '이 사진은 열 수 없어요. 다른 사진으로 해 보세요.');

  // 대화에 넣을 사진. base는 사진 주소의 앞부분(…/room/images/), image는 { id, width, height }.
  // 넣을 자리의 태그는 부르는 쪽이 정한다(모임방은 새 탭으로 여는 링크, 펫은 눌러서 키우는 단추).
  const picture = (base, image) => {
    const img = document.createElement('img');
    img.src = `${base}${image.id}`;
    img.width = image.width;
    img.height = image.height;
    img.loading = 'lazy';
    img.decoding = 'async';
    img.alt = '사진';
    return img;
  };

  // 사진을 그릴 수 없는 곳(말풍선, 알림)에 쓸 글
  const label = (message) => (message.image ? (message.body ? `(사진) ${message.body}` : '(사진)') : message.body);

  // 말을 보내는 fetch 요청. 사진이 붙으면 multipart로 보낸다(Content-Type은 브라우저가 경계와 함께 붙인다).
  const request = (body, photo) => {
    if (!photo) {
      return {
        method: 'POST',
        headers: { 'Content-Type': 'application/x-www-form-urlencoded;charset=UTF-8', 'X-Room': '1' },
        body: new URLSearchParams({ body }),
        credentials: 'same-origin',
      };
    }
    const data = new FormData();
    data.append('body', body);
    data.append('width', photo.width);
    data.append('height', photo.height);
    data.append('image', photo.blob, 'photo.jpg');
    return { method: 'POST', headers: { 'X-Room': '1' }, body: data, credentials: 'same-origin' };
  };

  // 붙여 넣거나 끌어다 놓은 것 가운데 첫 사진
  const firstImage = (files) => [...(files || [])].find((file) => /^image\//.test(file.type)) || null;

  window.RoomPhoto = { prepare, problem, picture, label, request, firstImage };
})();
