"""Draw a design preview of Quiet. This is not a screenshot from a television."""

from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parents[1]
WALL = ROOT / "app" / "src" / "main" / "assets" / "wallpapers" / "alpine.jpg"
OUT = Path(__file__).resolve().parent / "home-preview.png"
FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"


def main() -> None:
    image = Image.open(WALL).convert("RGB")
    width, height = image.size
    gradient = Image.new("L", (1, height), 0)
    mask = gradient.load()
    for y in range(height):
        if y < height * 0.28:
            mask[0, y] = int(110 * (1 - y / (height * 0.28)))
        elif y > height * 0.58:
            mask[0, y] = int(160 * ((y - height * 0.58) / (height * 0.42)))
        else:
            mask[0, y] = 0
    veil = Image.new("RGB", (width, height), (0, 0, 0))
    image = Image.composite(veil, image, gradient.resize((width, height)))

    draw = ImageDraw.Draw(image)
    light = ImageFont.truetype(FONT, 92)
    small = ImageFont.truetype(FONT, 28)
    label_font = ImageFont.truetype(FONT, 22)
    draw.text((78, 58), "7:04", font=light, fill=(245, 245, 247))
    draw.text((78, 168), "Tuesday, October 20", font=small, fill=(210, 210, 214))

    tiles = [
        ((88, 124, 168), "N"),
        ((214, 168, 92), "Y"),
        ((92, 122, 112), "P"),
        ((120, 96, 150), "M"),
        ((70, 78, 90), None),
    ]
    tile = 104
    gap = 36
    total = len(tiles) * tile + (len(tiles) - 1) * gap
    left = (width - total) // 2
    top = height - 210
    focused = 1
    for index, (color, letter) in enumerate(tiles):
        size = tile + (16 if index == focused else 0)
        x = left + index * (tile + gap) - (8 if index == focused else 0)
        y = top - (10 if index == focused else 0)
        if index == focused:
            draw.text((x - 6, y - 40), "Your app", font=label_font, fill=(245, 245, 247))
        radius = 22
        draw.rounded_rectangle((x, y, x + size, y + size), radius=radius, fill=color)
        if letter:
            glyph = ImageFont.truetype(FONT, 42)
            bbox = draw.textbbox((0, 0), letter, font=glyph)
            draw.text(
                (x + (size - (bbox[2] - bbox[0])) / 2, y + (size - (bbox[3] - bbox[1])) / 2 - 4),
                letter,
                font=glyph,
                fill=(245, 245, 247),
            )
        else:
            # Apps glyph: four squares.
            cell = 16
            origin_x = x + size / 2 - cell - 4
            origin_y = y + size / 2 - cell - 4
            for row in range(2):
                for col in range(2):
                    cx = origin_x + col * (cell + 8)
                    cy = origin_y + row * (cell + 8)
                    draw.rounded_rectangle((cx, cy, cx + cell, cy + cell), radius=3, fill=(245, 245, 247))
        if index == focused:
            draw.rounded_rectangle(
                (x - 3, y - 3, x + size + 3, y + size + 3),
                radius=radius + 2,
                outline=(245, 245, 247),
                width=3,
            )
    image = image.filter(ImageFilter.UnsharpMask(radius=1, percent=40, threshold=2))
    image.save(OUT, "PNG", optimize=True)
    print(OUT, image.size)


if __name__ == "__main__":
    main()
