
import './BookFlipAnimation.css';

export default function BookFlipAnimation() {
  const pages = [
    'DISCOVER',
    'EXPLORE',
    'IMAGINE',
    'LEARN',
    'CREATE'
  ];

  return (
    <div className="book-animation">
      <div className="book">

        <div className="book-left">
          <div className="page-content">
            <span>ASHOKA</span>
            <div className="page-lines" />
            <div className="page-lines short" />
          </div>
        </div>

        <div className="book-right">
          <div className="page-content">
            <span>READ</span>
            <div className="page-lines" />
            <div className="page-lines" />
            <div className="page-lines short" />
          </div>

          {pages.map((page, index) => (
            <div
              key={page}
              className={`flip-page flip-page-${index + 1}`}
            >
              <div className="page-front">
                <span>{page}</span>
                <div className="page-lines" />
                <div className="page-lines" />
                <div className="page-lines short" />
              </div>

              <div className="page-back">
                <div className="page-lines" />
                <div className="page-lines" />
                <div className="page-lines short" />
              </div>
            </div>
          ))}
        </div>

      </div>

      <div className="book-shadow" />
    </div>
  );
}
