-- D-30: three prepared products shared a picture with another one and now have their own (milk 3.2 % and 2.5 %, sour cream 350 g).
-- The base is seeded once (D-42), so a stand that has it already needs this update. A picture somebody replaced is not touched.
UPDATE product SET image_url = replace(image_url, '/product-images/milk.webp', '/product-images/milk-3-2.webp')
 WHERE is_demo AND name_ru = 'Молоко 3,2 % 1 л' AND image_url LIKE '%/product-images/milk.webp';
UPDATE product SET image_url = replace(image_url, '/product-images/milk.webp', '/product-images/milk-2-5.webp')
 WHERE is_demo AND name_ru = 'Молоко 2,5 % 1 л' AND image_url LIKE '%/product-images/milk.webp';
UPDATE product SET image_url = replace(image_url, '/product-images/sour-cream.webp', '/product-images/sour-cream-350.webp')
 WHERE is_demo AND name_ru = 'Сметана 20 % 350 г' AND image_url LIKE '%/product-images/sour-cream.webp';
